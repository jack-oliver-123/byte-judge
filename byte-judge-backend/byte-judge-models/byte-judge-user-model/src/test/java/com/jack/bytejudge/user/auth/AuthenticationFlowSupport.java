package com.jack.bytejudge.user.auth;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Shared gateway, user service, and infrastructure for the real HTTP flow tests. */
final class AuthenticationFlowSupport implements AutoCloseable {
    static final JsonMapper JSON = JsonMapper.builder().build();

    private final String runId = UUID.randomUUID().toString().replace("-", "");
    private final Map<String, String> extraEnvironment;
    private final int userInstances;
    private final java.util.concurrent.atomic.AtomicInteger probeCounter = new java.util.concurrent.atomic.AtomicInteger();
    private final String discoveryGroup = "AUTH_HTTP_" + runId;
    private final String configGroup = "AUTH_CONFIG_" + runId;
    final Administrator administrator = new Administrator("http_admin", "admin-secret-" + UUID.randomUUID());
    final FixtureUser ordinaryUser = new FixtureUser("fixture_user",
            "ordinary-secret-" + UUID.randomUUID(), "user", "normal");
    final FixtureUser disabledUser = new FixtureUser("fixture_disabled",
            "disabled-secret-" + UUID.randomUUID(), "user", "disabled");
    private final Path backend = backendDirectory();
    private final Path logs = backend.resolve("log/build/auth-http-" + runId);
    private final List<AutoCloseable> resources = new ArrayList<>();
    private final List<RunningApplication> applications = new ArrayList<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final Map<String, String> environment = new HashMap<>();
    final String internalCredential = "internal-"
            + UUID.randomUUID().toString().replace("-", "")
            + UUID.randomUUID().toString().replace("-", "");
    private final java.util.concurrent.atomic.AtomicInteger fixtureCounter =
            new java.util.concurrent.atomic.AtomicInteger();
    private int gatewayPort;
    private int userPort;
    private int userHealthPort;
    private int secondUserPort;
    private RunningApplication user;
    private RunningApplication secondUser;
    private String userClasspath;
    private String gatewayClasspath;
    private MySQLContainer database;
    private GenericContainer<?> nacos;
    private GenericContainer<?> redis;
    private String redisPassword;
    private LettuceConnectionFactory redisConnectionFactory;
    private StringRedisTemplate redisTemplate;
    private org.springframework.data.redis.core.RedisTemplate<String, Object> sessionRedisTemplate;
    private Map<String, String> userEnvironment = Map.of();

    AuthenticationFlowSupport() {
        this(Map.of(), 1);
    }

    AuthenticationFlowSupport(Map<String, String> extraEnvironment) {
        this(extraEnvironment, 1);
    }

    AuthenticationFlowSupport(Map<String, String> extraEnvironment, int userInstances) {
        this.extraEnvironment = Map.copyOf(extraEnvironment);
        this.userInstances = userInstances;
    }

    void start() throws Exception {
        start(null);
    }

    ProblemDraftFixture startWithProblemDraft() throws Exception {
        var draft = new ProblemDraftFixture();
        start(draft);
        return draft;
    }

    private void start(ProblemDraftFixture draft) throws Exception {
        Files.createDirectories(logs);
        Path gatewayTarget = backend.resolve("byte-judge-gateway/target");
        Path classpathFile = gatewayTarget.resolve("test-runtime-classpath.txt");
        assertThat(classpathFile).as("First build Gateway with -am test-compile -DskipTests").isRegularFile();
        assertThat(gatewayTarget.resolve("classes")).isDirectory();
        gatewayClasspath = gatewayTarget.resolve("classes") + System.getProperty("path.separator")
                + Files.readString(classpathFile, StandardCharsets.UTF_8).strip();
        userClasspath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));

        database = track(new MySQLContainer(DockerImageName.parse("mysql:8.4.13"))
                .withDatabaseName("auth_http_test").withUsername("auth_http_test")
                .withPassword(UUID.randomUUID().toString())
                // The problem fixture creates its own schema/account from the host, so the
                // disposable root account must be reachable over the mapped port.
                .withEnv("MYSQL_ROOT_HOST", "%"));
        database.start();
        redisPassword = UUID.randomUUID().toString();
        redis = track(new GenericContainer<>(DockerImageName.parse("redis:7.4.12"))
                .withExposedPorts(6379).withCommand("redis-server", "--requirepass", redisPassword)
                .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*\\n", 1)));
        redis.start();
        // Read the rate-limit keys through a direct client: a docker exec round trip can outlast the
        // short test block and turn a TTL assertion into a false failure under load.
        var redisConfiguration = new RedisStandaloneConfiguration(
                redis.getHost(), redis.getMappedPort(6379));
        redisConfiguration.setPassword(RedisPassword.of(redisPassword));
        redisConnectionFactory = new LettuceConnectionFactory(redisConfiguration);
        redisConnectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(redisConnectionFactory);
        // Same key/hash-key/value serializers as Spring Session's own template, so a test can
        // snapshot and restore a complete session hash without decoding the contract by hand.
        sessionRedisTemplate = new org.springframework.data.redis.core.RedisTemplate<>();
        sessionRedisTemplate.setConnectionFactory(redisConnectionFactory);
        sessionRedisTemplate.setKeySerializer(org.springframework.data.redis.serializer.RedisSerializer.string());
        sessionRedisTemplate.setHashKeySerializer(
                org.springframework.data.redis.serializer.RedisSerializer.string());
        sessionRedisTemplate.setDefaultSerializer(
                new org.springframework.data.redis.serializer.JdkSerializationRedisSerializer());
        sessionRedisTemplate.afterPropertiesSet();
        nacos = startNacos();
        publishNacosConfigs();

        environment.put("SPRING_PROFILES_ACTIVE", "auth-http-test");
        environment.put("NACOS_SERVER_ADDR", nacos.getHost() + ":" + nacos.getMappedPort(8848));
        environment.put("NACOS_CONFIG_GROUP", configGroup);
        environment.put("NACOS_CONFIG_NAMESPACE", "public");
        environment.put("SPRING_CLOUD_NACOS_DISCOVERY_SERVER_ADDR", nacos.getHost() + ":" + nacos.getMappedPort(8848));
        environment.put("SPRING_CLOUD_NACOS_DISCOVERY_GROUP", discoveryGroup);
        environment.put("SPRING_CLOUD_NACOS_DISCOVERY_IP", "127.0.0.1");
        environment.put("SPRING_CLOUD_NACOS_DISCOVERY_ENABLED", "true");
        environment.put("SPRING_CLOUD_DISCOVERY_ENABLED", "true");
        environment.put("SPRING_DATA_REDIS_HOST", redis.getHost());
        environment.put("SPRING_DATA_REDIS_PORT", redis.getMappedPort(6379).toString());
        environment.put("SPRING_DATA_REDIS_PASSWORD", redisPassword);
        environment.put("SPRING_DATA_REDIS_CONNECT_TIMEOUT", "5s");
        environment.put("SPRING_DATA_REDIS_TIMEOUT", "10s");
        environment.put("SPRING_SESSION_DATA_REDIS_NAMESPACE", "auth-http:" + runId);
        environment.put("BYTE_JUDGE_SESSION_COOKIE_SECURE", "false");
        environment.put("BYTE_JUDGE_INTERNAL_GATEWAY_CREDENTIAL", internalCredential);
        environment.put("BYTE_JUDGE_INTERNAL_PROBLEM_CREDENTIAL", "problem-http-test-" + runId);
        environment.put("BYTE_JUDGE_INTERNAL_CONTEST_CREDENTIAL", "contest-http-test-" + runId);
        environment.put("BYTE_JUDGE_INTERNAL_CONTEST_FIXTURE_CREDENTIAL",
                "contest-fixture-http-test-" + runId);
        environment.put("BYTE_JUDGE_INTERNAL_CONTEST_SUBMISSION_CREDENTIAL",
                "contest-submission-http-test-" + runId);
        environment.put("BYTE_JUDGE_INTERNAL_SUBMISSION_MATERIAL_CREDENTIAL",
                "submission-material-http-test-" + runId);
        // Short block duration for rate-limit acceptance; production defaults stay 10/15m.
        environment.put("BYTE_JUDGE_AUTH_RATE_LIMIT_BLOCK_DURATION", "30s");
        environment.put("BYTE_JUDGE_AUTH_RATE_LIMIT_NAMESPACE", "auth-http:" + runId + ":login");
        environment.put("BYTE_JUDGE_AUDIT_WORKER_ID", "0");
        environment.put("BYTE_JUDGE_AUDIT_DATACENTER_ID", "0");
        // External configuration is part of this slice's contract: both services import the
        // required documents below from the disposable Nacos container. Do not pin
        // SPRING_CONFIG_IMPORT here, or the test would bypass the deployment path.
        environment.put("SERVER_ADDRESS", "127.0.0.1");
        environment.put("MANAGEMENT_SERVER_ADDRESS", "127.0.0.1");
        environment.put("MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE", "health");
        environment.put("MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS", "always");
        environment.put("MANAGEMENT_HEALTH_DB_ENABLED", "true");
        environment.put("MANAGEMENT_HEALTH_REDIS_ENABLED", "true");
        environment.put("MANAGEMENT_HEALTH_RABBIT_ENABLED", "false");
        environment.put("BYTE_JUDGE_LOG_DIR", logs.toString());
        environment.put("BYTE_JUDGE_RUNTIME_DIR", logs.resolve("runtime").toString());
        environment.put("SERVER_TOMCAT_ACCESSLOG_ENABLED", "true");
        environment.put("SERVER_TOMCAT_ACCESSLOG_BUFFERED", "false");
        environment.put("SERVER_TOMCAT_ACCESSLOG_PATTERN", "%m %U %s %{X-Request-ID}o");
        environment.put("BYTE_JUDGE_AUTH9_RACE_DIR", logs.resolve("race").toString());
        environment.put("BYTE_JUDGE_AUTH12_PROBE_DIR", logs.resolve("probe").toString());
        environment.putAll(extraEnvironment);
        Files.createDirectories(logs.resolve("race"));
        Files.createDirectories(logs.resolve("probe"));

        userEnvironment = Map.of(
                // Bounded socket timeouts keep a paused database observable as a failure
                // instead of hanging a pooled query indefinitely during fault injection.
                "SPRING_DATASOURCE_URL", boundedJdbcUrl(database.getJdbcUrl()),
                "SPRING_DATASOURCE_USERNAME", database.getUsername(),
                "SPRING_DATASOURCE_PASSWORD", database.getPassword(),
                "SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE", "3",
                "SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT", "5000",
                "SPRING_FLYWAY_ENABLED", "true",
                // User-owned audit identifiers; kept here so the authentication slice stays
                // runnable once the audit slice is merged.
                "BYTE_JUDGE_AUDIT_WORKER_ID", "0",
                "BYTE_JUDGE_AUDIT_DATACENTER_ID", "0");
        initializeAdministrator(userEnvironment);
        createFixtureUser(ordinaryUser);
        createFixtureUser(disabledUser);

        try (var port = reservePort(); var managementPort = reservePort()) {
            userPort = port.getLocalPort();
            int healthPort = managementPort.getLocalPort();
            port.close();
            managementPort.close();
            userHealthPort = healthPort;
            user = launch("user", userClasspath, "com.jack.bytejudge.user.UserApplication", List.of(),
                    webEnvironment(userEnvironment, "user", userPort, healthPort));
            awaitHealth(user, healthPort, true);
            awaitDiscovery(nacos, "byte-judge-user-model", userPort);
        }
        if (userInstances > 1) {
            startSecondUser();
        }
        try (var port = reservePort(); var managementPort = reservePort()) {
            gatewayPort = port.getLocalPort();
            int healthPort = managementPort.getLocalPort();
            port.close();
            managementPort.close();
            var gateway = launch("gateway", gatewayClasspath, "com.jack.bytejudge.gateway.GatewayApplication", List.of(),
                    webEnvironment(Map.of(), "gateway", gatewayPort, healthPort));
            awaitHealth(gateway, healthPort, false);
            awaitDiscovery(nacos, "byte-judge-gateway", gatewayPort);
        }
        if (draft != null) {
            draft.start();
        }
        System.out.println("AUTH_HTTP_READY profile=auth-http-test group=" + discoveryGroup + " logs=" + logs);
    }

    private GenericContainer<?> startNacos() throws Exception {
        // Nacos derives the client gRPC port from the API port + 1000. Reserve BOTH
        // host ports before asking Docker to bind them; arbitrary independent mappings break discovery.
        int apiPort;
        try (var pair = reserveNacosPorts()) {
            apiPort = pair.api().getLocalPort();
        }
        String token = Base64.getEncoder().encodeToString((UUID.randomUUID().toString()
                + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8));
        var nacos = track(new GenericContainer<>(DockerImageName.parse("nacos/nacos-server:v3.3.0"))
                .withExposedPorts(8848, 9848, 8080)
                .withEnv("MODE", "standalone").withEnv("NACOS_AUTH_ENABLE", "false")
                .withEnv("NACOS_AUTH_TOKEN", token)
                .withEnv("NACOS_AUTH_IDENTITY_KEY", "auth-http-test")
                .withEnv("NACOS_AUTH_IDENTITY_VALUE", runId)
                .withEnv("JVM_XMS", "256m").withEnv("JVM_XMX", "512m").withEnv("JVM_XMN", "128m")
                .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                        binding(apiPort, 8848), binding(apiPort + 1000, 9848), binding(0, 8080)))
                .waitingFor(Wait.forHttp("/v3/console/health/readiness").forPort(8080)
                        .forStatusCode(200).withStartupTimeout(Duration.ofMinutes(3))));
        nacos.start();
        assertThat(nacos.getMappedPort(9848)).isEqualTo(nacos.getMappedPort(8848) + 1000);
        return nacos;
    }

    /** Publish the same non-sensitive templates a deployment imports, into an isolated group. */
    private void publishNacosConfigs() throws Exception {
        Path directory = backend.resolve("infra/nacos/config");
        for (String dataId : List.of("byte-judge-common.yml", "byte-judge-gateway.yml",
                "byte-judge-user-model.yml", "byte-judge-problem-model.yml")) {
            publishNacosConfig(dataId, Files.readString(directory.resolve(dataId), StandardCharsets.UTF_8));
        }
    }

    private void publishNacosConfig(String dataId, String content) throws Exception {
        var body = "dataId=" + encode(dataId) + "&groupName=" + encode(configGroup)
                + "&namespaceId=public&type=yaml&content=" + encode(content);
        var request = HttpRequest.newBuilder(nacosUri("/nacos/v3/admin/cs/config"))
                // Container API can be slow while the full build runs in parallel.
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("auth-http-test", runId)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(JSON.readTree(response.body()).path("code").asInt(-1)).as(response.body()).isZero();
    }

    private void deleteNacosConfig(String dataId) throws Exception {
        var body = "dataId=" + encode(dataId) + "&groupName=" + encode(configGroup)
                + "&namespaceId=public";
        var request = HttpRequest.newBuilder(nacosUri("/nacos/v3/admin/cs/config"))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("auth-http-test", runId)
                .method("DELETE", HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(JSON.readTree(response.body()).path("code").asInt(-1)).as(response.body()).isZero();
    }

    void removeCommonConfig() throws Exception {
        deleteNacosConfig("byte-judge-common.yml");
    }

    void restoreCommonConfig() throws Exception {
        publishNacosConfig("byte-judge-common.yml", Files.readString(
                backend.resolve("infra/nacos/config/byte-judge-common.yml"), StandardCharsets.UTF_8));
    }

    void removeUserConfig() throws Exception {
        deleteNacosConfig("byte-judge-user-model.yml");
    }

    void restoreUserConfig() throws Exception {
        publishNacosConfig("byte-judge-user-model.yml", Files.readString(
                backend.resolve("infra/nacos/config/byte-judge-user-model.yml"), StandardCharsets.UTF_8));
    }

    private URI nacosUri(String path) {
        return URI.create("http://" + nacos.getHost() + ":" + nacos.getMappedPort(8848) + path);
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private void initializeAdministrator(Map<String, String> userEnvironment) throws Exception {
        var admin = launch("create-admin", userClasspath, "com.jack.bytejudge.user.UserApplication",
                List.of("--create-admin"), userEnvironment);
        byte[] input = JSON.writeValueAsBytes(Map.of("account", administrator.account,
                "password", administrator.password, "confirmation", administrator.password));
        try (var stdin = admin.process().getOutputStream()) {
            stdin.write(input);
        }
        assertThat(admin.process().waitFor(45, TimeUnit.SECONDS)).as("Admin command timeout; %s", admin.log()).isTrue();
        assertThat(admin.process().exitValue()).as(admin.output()).isZero();
        assertThat(admin.output()).contains("ADMIN_CREATED").doesNotContain(administrator.password);
    }

    /** Ordinary and disabled accounts exist only as fixtures; the slice has no public registration. */
    private void createFixtureUser(FixtureUser user) throws Exception {
        PasswordEncoder encoder = new DelegatingPasswordEncoder("argon2",
                Map.of("argon2", new Argon2PasswordEncoder(16, 32, 1, 65_536, 3)));
        try (var connection = java.sql.DriverManager.getConnection(
                database.getJdbcUrl(), database.getUsername(), database.getPassword());
             var statement = connection.prepareStatement(
                     "INSERT INTO user_account (account, password_hash, role, status) VALUES (?, ?, ?, ?)")) {
            statement.setString(1, user.account());
            statement.setString(2, encoder.encode(user.password()));
            statement.setString(3, user.role());
            statement.setString(4, user.status());
            assertThat(statement.executeUpdate()).isEqualTo(1);
        }
    }

    private Map<String, String> webEnvironment(Map<String, String> extra, String service, int port, int healthPort) {
        var result = new HashMap<>(extra);
        result.put("SERVER_PORT", Integer.toString(port));
        result.put("MANAGEMENT_SERVER_PORT", Integer.toString(healthPort));
        result.put("SERVER_TOMCAT_BASEDIR", logs.resolve("runtime/" + service).toString());
        result.put("SERVER_TOMCAT_ACCESSLOG_DIRECTORY", logs.resolve(service + "/access").toString());
        // No web-ingress pin: the flag comes from each service's required Nacos document.
        return result;
    }

    private RunningApplication launch(String name, String classpath, String mainClass,
                                      List<String> options, Map<String, String> overrides) throws Exception {
        return launch(name, classpath, mainClass, options, overrides, logs.resolve("homes/" + name));
    }

    private RunningApplication launch(String name, String classpath, String mainClass,
                                      List<String> options, Map<String, String> overrides, Path configHome) throws Exception {
        Files.createDirectories(configHome);
        Path arguments = logs.resolve(name + ".args");
        Files.writeString(arguments, "-Xmx256m\n-Dfile.encoding=UTF-8\n-Duser.home=\""
                + configHome.toString().replace('\\', '/') + "\"\n-DJM.LOG.PATH=\""
                + logs.resolve(name + "/nacos").toString().replace('\\', '/')
                + "\"\n-cp\n\"" + classpath.replace('\\', '/') + "\"\n" + mainClass + "\n"
                + String.join("\n", options) + "\n", StandardCharsets.UTF_8);
        Path output = logs.resolve(name + ".console.log");
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "@" + arguments).directory(logs.toFile()).redirectErrorStream(true).redirectOutput(output.toFile());
        // Keep only OS essentials. Inherited Spring/infra/JVM settings must never select a local environment.
        var inherited = new HashMap<>(builder.environment());
        builder.environment().clear();
        for (String key : List.of("SystemRoot", "WINDIR", "ComSpec", "PATH", "PATHEXT", "TEMP", "TMP",
                "USERPROFILE", "HOME", "APPDATA", "LOCALAPPDATA")) {
            if (inherited.containsKey(key)) {
                builder.environment().put(key, inherited.get(key));
            }
        }
        builder.environment().putAll(environment);
        builder.environment().putAll(overrides);
        var application = new RunningApplication(builder.start(), output);
        applications.add(application);
        resources.add(application);
        return application;
    }

    record ProbeResult(int exitCode, String output) { }

    /**
     * Starts a deliberately short-lived user process that is expected to fail before serving.
     * It is not tracked as a live application, so it cannot fail later health assertions.
     */
    ProbeResult startProbe(Map<String, String> overrides, Duration timeout) throws Exception {
        return startProbe(overrides, timeout, logs.resolve("homes/probe-" + UUID.randomUUID()));
    }

    private ProbeResult startProbe(Map<String, String> overrides, Duration timeout, Path configHome) throws Exception {
        Files.createDirectories(configHome);
        Path arguments = logs.resolve("probe-" + probeCounter.incrementAndGet() + ".args");
        Files.writeString(arguments, "-Xmx256m\n-Dfile.encoding=UTF-8\n-Duser.home=\""
                + configHome.toString().replace('\\', '/') + "\"\n-DJM.LOG.PATH=\""
                + logs.resolve("probe/nacos").toString().replace('\\', '/')
                + "\"\n-cp\n\"" + userClasspath.replace('\\', '/') + "\"\n"
                + "com.jack.bytejudge.user.UserApplication\n", StandardCharsets.UTF_8);
        Path output = logs.resolve("probe-" + probeCounter.get() + ".console.log");
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "@" + arguments).directory(logs.toFile()).redirectErrorStream(true)
                .redirectOutput(output.toFile());
        var inherited = new HashMap<>(builder.environment());
        builder.environment().clear();
        for (String key : List.of("SystemRoot", "WINDIR", "ComSpec", "PATH", "PATHEXT", "TEMP", "TMP",
                "USERPROFILE", "HOME", "APPDATA", "LOCALAPPDATA")) {
            if (inherited.containsKey(key)) {
                builder.environment().put(key, inherited.get(key));
            }
        }
        builder.environment().putAll(environment);
        builder.environment().putAll(userEnvironment);
        builder.environment().put("SERVER_PORT", "0");
        builder.environment().put("MANAGEMENT_SERVER_PORT", "0");
        builder.environment().put("SPRING_CLOUD_NACOS_DISCOVERY_ENABLED", "false");
        builder.environment().put("SPRING_CLOUD_DISCOVERY_ENABLED", "false");
        builder.environment().putAll(overrides);
        var process = builder.start();
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new AssertionError("Probe process did not exit within " + timeout + "; " + output);
            }
            return new ProbeResult(process.exitValue(), Files.readString(output, StandardCharsets.UTF_8));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    void awaitUserConfigSnapshot() throws Exception {
        Path configHome = logs.resolve("homes/user");
        await("user Nacos configuration snapshot", Duration.ofSeconds(20), () -> {
            try (var files = Files.walk(configHome)) {
                return files.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().equals("byte-judge-user-model.yml"))
                        .anyMatch(path -> {
                            try {
                                return Files.readString(path).contains("ingress: false");
                            } catch (IOException unreadable) {
                                return false;
                            }
                        });
            }
        });
    }

    void disconnectNacos() throws Exception {
        // Pause the disposable server: same address and data, but no request or heartbeat is
        // answered. This is a real runtime disconnection without depending on a cold restart.
        nacos.getDockerClient().pauseContainerCmd(nacos.getContainerId()).exec();
        awaitContainerPaused(nacos, true, Duration.ofSeconds(30));
        System.out.println("NACOS_RUNTIME disconnected");
    }

    void reconnectNacos() throws Exception {
        nacos.getDockerClient().unpauseContainerCmd(nacos.getContainerId()).exec();
        awaitContainerPaused(nacos, false, Duration.ofSeconds(30));
        URI ready = URI.create("http://" + nacos.getHost() + ":" + nacos.getMappedPort(8080)
                + "/v3/console/health/readiness");
        try {
            await("resumed Nacos readiness", Duration.ofMinutes(2), () -> get(ready).statusCode() == 200);
        } catch (AssertionError failedReadiness) {
            throw new AssertionError("Resumed Nacos never became ready; container state="
                    + containerState(nacos).getState(), failedReadiness);
        }
        awaitDiscovery(nacos, "byte-judge-user-model", userPort);
        awaitDiscovery(nacos, "byte-judge-gateway", gatewayPort);
        System.out.println("NACOS_RUNTIME reconnected and both services registered");
    }

    private void awaitContainerPaused(GenericContainer<?> container, boolean paused, Duration timeout)
            throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (containerState(container).getState().getPaused() == paused) {
                return;
            }
            TimeUnit.MILLISECONDS.sleep(200);
        }
        throw new AssertionError(container.getDockerImageName() + " did not reach paused=" + paused
                + "; state=" + containerState(container).getState());
    }

    private com.github.dockerjava.api.command.InspectContainerResponse containerState(
            GenericContainer<?> container) {
        return container.getDockerClient().inspectContainerCmd(container.getContainerId()).exec();
    }

    /** Pauses a disposable dependency: the address stays reachable but no work completes. */
    void pauseRedis() throws Exception {
        pauseContainer(redis);
    }

    void resumeRedis() throws Exception {
        resumeContainer(redis);
    }

    void pauseDatabase() throws Exception {
        pauseContainer(database);
    }

    void resumeDatabase() throws Exception {
        resumeContainer(database);
    }

    private void pauseContainer(GenericContainer<?> container) throws Exception {
        container.getDockerClient().pauseContainerCmd(container.getContainerId()).exec();
        awaitContainerPaused(container, true, Duration.ofSeconds(30));
        System.out.println("DEPENDENCY_RUNTIME paused " + container.getDockerImageName());
    }

    private void resumeContainer(GenericContainer<?> container) throws Exception {
        container.getDockerClient().unpauseContainerCmd(container.getContainerId()).exec();
        awaitContainerPaused(container, false, Duration.ofSeconds(30));
        System.out.println("DEPENDENCY_RUNTIME resumed " + container.getDockerImageName());
    }

    void setInternalVerificationDelay(Duration delay) throws Exception {
        Path probeDirectory = logs.resolve("probe");
        Files.createDirectories(probeDirectory);
        Files.writeString(probeDirectory.resolve("internal-verify-delay-ms"),
                Long.toString(delay.toMillis()), StandardCharsets.UTF_8);
    }

    void clearInternalVerificationDelay() throws Exception {
        Files.deleteIfExists(logs.resolve("probe").resolve("internal-verify-delay-ms"));
    }

    /** Polls a gateway response until the dependency has recovered. */
    void awaitGatewayStatus(Browser browser, String path, int expected, Duration timeout) throws Exception {
        await("gateway HTTP " + expected + " for " + path, timeout,
                () -> getNoWait(browser, path).statusCode() == expected);
    }

    record StartupEvidence(int healthStatus, String output) { }

    StartupEvidence startCachedConfigOnlyUser() throws Exception {
        return startIsolatedUser("cached-user", logs.resolve("homes/user"));
    }

    StartupEvidence startRecoveredConfigUser() throws Exception {
        return startIsolatedUser("recovered-user", logs.resolve("homes/recovered-user"));
    }

    private StartupEvidence startIsolatedUser(String name, Path configHome) throws Exception {
        try (var port = reservePort(); var management = reservePort()) {
            int healthPort = management.getLocalPort();
            var extra = new HashMap<>(webEnvironment(userEnvironment, name, port.getLocalPort(), healthPort));
            extra.put("SPRING_CLOUD_NACOS_DISCOVERY_ENABLED", "false");
            extra.put("SPRING_CLOUD_DISCOVERY_ENABLED", "false");
            extra.put("SPRING_CLOUD_NACOS_CONFIG_TIMEOUT", "1000");
            extra.put("BYTE_JUDGE_LOG_DIR", logs.resolve(name).toString());
            port.close();
            management.close();
            var application = launch(name, userClasspath, "com.jack.bytejudge.user.UserApplication",
                    List.of(), extra, configHome);
            try {
                awaitHealth(application, healthPort, true);
                int status = get(URI.create("http://127.0.0.1:" + healthPort + "/actuator/health")).statusCode();
                return new StartupEvidence(status, application.output());
            } finally {
                applications.remove(application);
                application.close();
            }
        }
    }

    ProbeResult startCachedUserWithDiscovery() throws Exception {
        return startProbe(Map.of("SPRING_CLOUD_NACOS_DISCOVERY_ENABLED", "true",
                "SPRING_CLOUD_DISCOVERY_ENABLED", "true", "SPRING_CLOUD_NACOS_CONFIG_TIMEOUT", "1000"),
                Duration.ofSeconds(150), logs.resolve("homes/user"));
    }

    void stopUserAndAwaitDeregistration() throws Exception {
        applications.remove(user);
        user.close();
        URI uri = nacosUri("/nacos/v3/client/ns/instance/list?serviceName=byte-judge-user-model&groupName="
                + discoveryGroup);
        await("user instance removed from discovery", Duration.ofSeconds(60), () -> {
            var response = get(uri);
            var body = JSON.readTree(response.body());
            if (response.statusCode() != 200 || body.path("code").asInt(-1) != 0) {
                return false;
            }
            for (var instance : body.path("data")) {
                if (instance.path("port").asInt() == userPort && instance.path("healthy").asBoolean()) {
                    return false;
                }
            }
            return true;
        });
        System.out.println("NACOS_RUNTIME user stopped and no healthy instance remains");
    }

    void restartUser() throws Exception {
        user = launch("user-restarted", userClasspath, "com.jack.bytejudge.user.UserApplication", List.of(),
                webEnvironment(userEnvironment, "user", userPort, userHealthPort));
        awaitHealth(user, userHealthPort, true);
        awaitDiscovery(nacos, "byte-judge-user-model", userPort);
        System.out.println("NACOS_RUNTIME user restarted and registered");
    }

    void awaitGatewayIdentity(Browser browser) throws Exception {
        await("gateway identity after user recovery", Duration.ofSeconds(60),
                () -> getNoWait(browser, "/api/v1/users/me").statusCode() == 200);
    }

    /**
     * A second user process with the same artifact, classpath, database, Redis and session
     * namespace. Only ports, Tomcat directories and the snowflake worker id differ, so a
     * request that works on both proves the shared contract rather than local memory.
     */
    private void startSecondUser() throws Exception {
        try (var port = reservePort(); var managementPort = reservePort()) {
            secondUserPort = port.getLocalPort();
            int healthPort = managementPort.getLocalPort();
            port.close();
            managementPort.close();
            var overrides = new HashMap<>(userEnvironment);
            // Audit/revocation identifiers are allocated per instance; a shared combination
            // would collide on the same tables.
            overrides.put("BYTE_JUDGE_AUDIT_WORKER_ID", "1");
            overrides.put("BYTE_JUDGE_LOG_DIR", logs.resolve("user-b").toString());
            overrides.put("BYTE_JUDGE_RUNTIME_DIR", logs.resolve("runtime/user-b").toString());
            secondUser = launch("user-b", userClasspath, "com.jack.bytejudge.user.UserApplication",
                    List.of(), webEnvironment(overrides, "user-b", secondUserPort, healthPort));
            awaitHealth(secondUser, healthPort, true);
            awaitDiscovery(nacos, "byte-judge-user-model", secondUserPort);
        }
    }

    int primaryUserPort() {
        return userPort;
    }

    int secondUserPort() {
        return secondUserPort;
    }

    /**
     * Starts the real problem service from its executable JAR with the same disposable Redis,
     * Nacos and MySQL server but its own schema and account, as a deployment would. The JAR
     * must be built by the normal backend build; this test never links problem classes.
     */
    URI userUriOn(int port, String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    HttpResponse<String> directGetOn(int port, Browser browser, String path,
                                     Map<String, String> headers) throws Exception {
        // Generous enough for a pooled connection to time out and be replaced during fault
        // injection; normal direct calls answer in milliseconds.
        var builder = HttpRequest.newBuilder(userUriOn(port, path)).timeout(Duration.ofSeconds(25)).GET();
        headers.forEach(builder::header);
        return browser.perform(builder);
    }

    HttpResponse<String> directPostOn(int port, Browser browser, String path,
                                     Map<String, String> headers, String body) throws Exception {
        var builder = HttpRequest.newBuilder(userUriOn(port, path)).timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        headers.forEach(builder::header);
        return browser.perform(builder);
    }

    CsrfToken csrfDirectOn(int port, Browser browser) throws Exception {
        var response = browser.perform(HttpRequest.newBuilder(userUriOn(port, "/api/v1/auth/csrf"))
                .timeout(Duration.ofSeconds(10)).GET());
        var body = JSON.readTree(response.body());
        return new CsrfToken(response, body.path("data").path("headerName").asText(),
                body.path("data").path("token").asText());
    }

    /** Which actually processed this response, based on its unique request id in access logs. */
    String awaitUserInstance(String method, String path, HttpResponse<String> response) throws Exception {
        String safePath = URI.create(path).getRawPath();
        int status = response.statusCode();
        String requestId = response.headers().firstValue("X-Request-ID").orElseThrow();
        String[] instance = new String[1];
        await("downstream user instance for " + safePath, Duration.ofSeconds(20), () -> {
            for (String service : List.of("user", "user-b")) {
                if (accessLogged(logs.resolve(service + "/access"), method, safePath, status, requestId)) {
                    instance[0] = service;
                    return true;
                }
            }
            return false;
        });
        System.out.println("AUTH_HTTP_INSTANCE " + method + " " + safePath + " requestId="
                + requestId + " instance=" + instance[0]);
        return instance[0];
    }

    String sessionNamespace() {
        String namespace = environment.get("SPRING_SESSION_DATA_REDIS_NAMESPACE");
        return namespace.endsWith(":") ? namespace : namespace + ":";
    }

    String sessionRedisKey(String sessionId) {
        return sessionNamespace() + "sessions:" + sessionId;
    }

    /** Runtime value the running instance applied, not the value this test intended to set. */
    int sessionMaxInactiveInterval(String sessionId) {
        Object value = sessionRedisTemplate.opsForHash()
                .get(sessionRedisKey(sessionId), "maxInactiveInterval");
        return ((Number) value).intValue();
    }

    boolean sessionHashExists(String sessionId) {
        return Boolean.TRUE.equals(sessionRedisTemplate.hasKey(sessionRedisKey(sessionId)));
    }

    Map<Object, Object> snapshotSession(String sessionId) {
        return sessionRedisTemplate.opsForHash().entries(sessionRedisKey(sessionId));
    }

    /** Puts back a complete session hash, as a stale node or an interrupted delete could. */
    void restoreSession(String sessionId, Map<Object, Object> fields) {
        String key = sessionRedisKey(sessionId);
        sessionRedisTemplate.opsForHash().putAll(key, fields);
        sessionRedisTemplate.expire(key, Duration.ofMinutes(35));
    }

    /**
     * Replaces a session hash with the attribute-only fragment a stale request's delta save
     * leaves behind after the original hash was deleted: no creation, last-access or interval
     * fields, and no tombstone, exactly like an expiry race.
     */
    void replaceSessionWithFragment(String sessionId, String attributeName) {
        String key = sessionRedisKey(sessionId);
        sessionRedisTemplate.delete(key);
        sessionRedisTemplate.opsForHash().put(key, "sessionAttr:" + attributeName, "fragment");
        sessionRedisTemplate.expire(key, Duration.ofMinutes(35));
    }

    long revokedSessionCount(String sessionId) throws Exception {
        try (var connection = connect();
             var statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM revoked_session WHERE sessionIdHash = ?")) {
            statement.setBytes(1, sha256(sessionId));
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getLong(1);
            }
        }
    }

    int revokedSessionHashLength(String sessionId) throws Exception {
        try (var connection = connect();
             var statement = connection.prepareStatement(
                     "SELECT LENGTH(sessionIdHash) FROM revoked_session WHERE sessionIdHash = ?")) {
            statement.setBytes(1, sha256(sessionId));
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getInt(1);
            }
        }
    }

    private static byte[] sha256(String value) throws Exception {
        return java.security.MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
    }

    Path raceDirectory() {
        return logs.resolve("race");
    }

    /** Waits until a coordinated request has loaded its session and is holding the response. */
    void awaitRaceLoaded(String token) throws Exception {
        Path loaded = raceDirectory().resolve(token + ".loaded");
        await("coordinated request " + token + " to load its session", Duration.ofSeconds(30),
                () -> Files.isRegularFile(loaded)
                        && !Files.readString(loaded, StandardCharsets.UTF_8).isBlank());
    }

    String raceLoadedSessionId(String token) throws Exception {
        return Files.readString(raceDirectory().resolve(token + ".loaded"), StandardCharsets.UTF_8).strip();
    }

    void releaseRace(String token) throws Exception {
        Files.writeString(raceDirectory().resolve(token + ".release"), "release", StandardCharsets.UTF_8);
    }

    Browser newBrowser() {
        return new Browser();
    }

    /** A browser whose TCP connection is bound to a distinct loopback source address. */
    Browser newBrowserAt(String sourceAddress) throws IOException {
        var address = InetAddress.getByName(sourceAddress);
        return new Browser(builder -> builder.localAddress(address));
    }

    Browser browserWithSession(String sessionId) {
        var browser = new Browser();
        browser.cookies.put("BJSESSION", sessionId);
        return browser;
    }

    /** Unique per request so downstream access evidence cannot be satisfied by an earlier request. */
    String probe(String path) {
        return path + (path.contains("?") ? "&" : "?") + "harnessProbe=" + runId + "-" + probeCounter.incrementAndGet();
    }

    /**
     * Explicit cookie jar: the JDK CookieManager silently drops this service's rotated session
     * cookie, and the jar also lets the tests state cookie clearing and rotation precisely.
     */
    final class Browser {
        private final Map<String, String> cookies = new java.util.LinkedHashMap<>();
        private final HttpClient client;

        Browser() {
            this(builder -> { });
        }

        Browser(java.util.function.Consumer<HttpClient.Builder> customizer) {
            var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3));
            customizer.accept(builder);
            this.client = builder.build();
        }

        String cookie(String name) {
            String value = cookies.get(name);
            if (value == null) {
                throw new AssertionError("missing " + name + " cookie");
            }
            return value;
        }

        boolean hasCookie(String name) {
            return cookies.containsKey(name);
        }

        HttpResponse<String> perform(HttpRequest.Builder builder) throws Exception {
            if (!cookies.isEmpty()) {
                builder.header("Cookie", cookies.entrySet().stream()
                        .map(entry -> entry.getKey() + "=" + entry.getValue())
                        .collect(java.util.stream.Collectors.joining("; ")));
            }
            var response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            for (String setCookie : response.headers().allValues("Set-Cookie")) {
                String[] parts = setCookie.split(";");
                String[] pair = parts[0].split("=", 2);
                String name = pair[0].strip();
                String value = pair.length > 1 ? pair[1].strip() : "";
                boolean cleared = value.isEmpty() || Arrays.stream(parts)
                        .anyMatch(part -> part.strip().toLowerCase(Locale.ROOT).startsWith("max-age=0"));
                if (cleared) {
                    cookies.remove(name);
                } else {
                    cookies.put(name, value);
                }
            }
            return response;
        }
    }

    static final class CsrfToken {
        final HttpResponse<String> response;
        final String headerName;
        final String token;

        CsrfToken(HttpResponse<String> response, String headerName, String token) {
            this.response = response;
            this.headerName = headerName;
            this.token = token;
        }

        HttpResponse<String> response() {
            return response;
        }

        String headerName() {
            return headerName;
        }

        String token() {
            return token;
        }
    }

    CsrfToken csrf(Browser browser) throws Exception {
        String path = probe("/api/v1/auth/csrf");
        var response = browser.perform(HttpRequest.newBuilder(gatewayUri(path))
                .timeout(Duration.ofSeconds(10)).GET());
        awaitUserAccess("GET", path, response);
        var body = JSON.readTree(response.body());
        return new CsrfToken(response, body.path("data").path("headerName").asText(),
                body.path("data").path("token").asText());
    }

    static final class LoginResult {
        final HttpResponse<String> response;

        LoginResult(HttpResponse<String> response) {
            this.response = response;
        }

        HttpResponse<String> response() {
            return response;
        }
    }

    LoginResult login(Browser browser, CsrfToken token, Credentials credentials) throws Exception {
        return login(browser, token, credentials, "");
    }

    LoginResult login(Browser browser, CsrfToken token, Credentials credentials, String extraJson)
            throws Exception {
        return new LoginResult(post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), token.token(), loginBody(credentials, extraJson)));
    }

    HttpResponse<String> registerRaw(Browser browser, CsrfToken token, String body) throws Exception {
        var builder = HttpRequest.newBuilder(gatewayUri(probe("/api/v1/auth/register")))
                .timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .header("Content-Type", "application/json")
                .header(token.headerName(), token.token());
        return browser.perform(builder);
    }

    String registerBody(String account, String password, String confirmation) throws Exception {
        return JSON.writeValueAsString(Map.of("account", account, "password", password,
                "confirmation", confirmation));
    }

    String registerRateLimitNamespace() {
        return "byte-judge:auth:register";
    }

    String loginBody(Credentials credentials) throws Exception {
        return loginBody(credentials, "");
    }

    String loginBody(Credentials credentials, String extraJson) throws Exception {
        var fields = new java.util.LinkedHashMap<>(Map.of("account", credentials.account(),
                "password", credentials.password()));
        if (!extraJson.isEmpty()) {
            fields.putAll(JSON.readValue(extraJson, Map.class));
        }
        return JSON.writeValueAsString(fields);
    }

    CsrfToken csrfDirect(Browser browser) throws Exception {
        return csrfDirectOn(userPort, browser);
    }

    /** Login through the gateway without waiting for the downstream access log (fast retries). */
    HttpResponse<String> loginRaw(Browser browser, CsrfToken token, Credentials credentials,
                                  Map<String, String> extraHeaders) throws Exception {
        var builder = HttpRequest.newBuilder(gatewayUri(probe("/api/v1/auth/login")))
                .timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofString(loginBody(credentials), StandardCharsets.UTF_8))
                .header("Content-Type", "application/json")
                .header(token.headerName(), token.token());
        extraHeaders.forEach(builder::header);
        return browser.perform(builder);
    }

    long redisPttl(String key) {
        Long ttl = redisTemplate.getExpire(key, TimeUnit.MILLISECONDS);
        return ttl == null ? -2L : ttl;
    }

    String loginRateLimitNamespace() {
        return environment.get("BYTE_JUDGE_AUTH_RATE_LIMIT_NAMESPACE");
    }

    List<String> redisKeys(String pattern) {
        var keys = redisTemplate.keys(pattern);
        return keys == null ? List.of() : keys.stream().sorted().toList();
    }

    void expireSoon(String key) {
        redisTemplate.expire(key, Duration.ofMillis(300));
    }

    /** Direct owner call used to prove an untrusted peer cannot choose the rate-limit source. */
    HttpResponse<String> directLoginRaw(Browser browser, CsrfToken token, Credentials credentials,
                                        Map<String, String> extraHeaders) throws Exception {
        var builder = HttpRequest.newBuilder(userUri("/api/v1/auth/login"))
                .timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofString(loginBody(credentials), StandardCharsets.UTF_8))
                .header("Content-Type", "application/json")
                .header(token.headerName(), token.token());
        extraHeaders.forEach(builder::header);
        return browser.perform(builder);
    }

    HttpResponse<String> logout(Browser browser, CsrfToken token) throws Exception {
        return post(browser, "/api/v1/auth/logout", null, token.headerName(), token.token(), "");
    }

    HttpResponse<String> post(Browser browser, String path, String contentType,
                              String headerName, String token, String body) throws Exception {
        String probed = probe(path);
        var builder = HttpRequest.newBuilder(gatewayUri(probed)).timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        if (token != null) {
            builder.header(headerName, token);
        }
        var response = browser.perform(builder);
        awaitUserAccess("POST", probed, response);
        return response;
    }

    Path userConsoleLog() {
        return logs.resolve("user.console.log");
    }

    String userLog() throws IOException {
        return Files.readString(userConsoleLog(), StandardCharsets.UTF_8);
    }

    void awaitUserLog(String expected) throws Exception {
        await("user log containing " + expected, Duration.ofSeconds(20),
                () -> Files.isRegularFile(userConsoleLog()) && userLog().contains(expected));
    }

    Path userApplicationLog() {
        return logs.resolve("user/application.log");
    }

    Path gatewayApplicationLog() {
        return logs.resolve("gateway/application.log");
    }

    void awaitApplicationLog(Path log, String expected, Duration timeout) throws Exception {
        await(log + " containing " + expected, timeout, () -> Files.isRegularFile(log)
                && Files.readString(log, StandardCharsets.UTF_8).contains(expected));
    }

    void awaitUserApplicationLog(String expected) throws Exception {
        awaitApplicationLog(userApplicationLog(), expected, Duration.ofSeconds(20));
    }

    void awaitGatewayApplicationLog(String expected) throws Exception {
        awaitApplicationLog(gatewayApplicationLog(), expected, Duration.ofSeconds(20));
    }

    void assertLogsExcludeSecrets(List<String> requestSecrets) throws Exception {
        var secrets = new ArrayList<>(requestSecrets);
        secrets.addAll(List.of(administrator.password(), ordinaryUser.password(), database.getPassword(),
                redisPassword, internalCredential, "{argon2}", "$argon2"));
        try (var files = Files.walk(logs)) {
            for (var file : files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".log")).toList()) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                assertThat(secrets.stream().anyMatch(content::contains))
                        .as("sensitive value must not appear in %s", file.getFileName()).isFalse();
            }
        }
    }

    HttpResponse<String> get(Browser browser, String path) throws Exception {
        String probed = probe(path);
        var response = browser.perform(HttpRequest.newBuilder(gatewayUri(probed))
                .timeout(Duration.ofSeconds(10)).GET());
        awaitUserAccess("GET", probed, response);
        return response;
    }

    /** Registers a disposable downstream probe for one service group and records every proxied request. */
    AutoCloseable registerSubmissionProbe(List<String> delivered) throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            String path = exchange.getRequestURI().getRawPath();
            if (query != null) {
                for (String parameter : query.split("&")) {
                    if (parameter.startsWith("harnessProbe=")) {
                        path += "?" + URLDecoder.decode(parameter, StandardCharsets.UTF_8);
                    }
                }
            }
            if (path.startsWith("/api/v1/submissions") || path.startsWith("/api/v1/runs")) {
                delivered.add(exchange.getRequestMethod() + " " + path);
            }
            byte[] body = ("{\"code\":0,\"data\":{},\"message\":\"ok\",\"requestId\":\"probe\","
                    + "\"serverTime\":\"2026-12-31T00:00:00Z\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
        int port = server.getAddress().getPort();
        URI uri = URI.create("http://" + nacos.getHost() + ":" + nacos.getMappedPort(8848)
                + "/nacos/v3/client/ns/instance");
        List<String> forms = List.of("byte-judge-submission-model", "byte-judge-problem-model").stream()
                .map(service -> "serviceName=" + service + "&groupName=" + discoveryGroup
                        + "&ip=127.0.0.1&port=" + port + "&healthy=true&enabled=true&ephemeral=true")
                .toList();
        for (String form : forms) {
            HttpResponse<String> registered = http.send(HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                    .header("Content-Type", "application/x-www-form-urlencoded").build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(registered.statusCode()).as(registered.body()).isEqualTo(200);
            assertThat(JSON.readTree(registered.body()).path("code").asInt(-1))
                    .as(registered.body()).isZero();
        }
        for (String service : List.of("byte-judge-submission-model", "byte-judge-problem-model")) {
            await("healthy Nacos registration for " + service + " probe", Duration.ofSeconds(45), () -> {
                var response = get(URI.create("http://" + nacos.getHost() + ":" + nacos.getMappedPort(8848)
                        + "/nacos/v3/client/ns/instance/list?serviceName=" + service
                        + "&groupName=" + discoveryGroup));
                if (response.statusCode() != 200) {
                    return false;
                }
                for (var instance : JSON.readTree(response.body()).path("data")) {
                    if (instance.path("healthy").asBoolean() && instance.path("port").asInt() == port) {
                        return true;
                    }
                }
                return false;
            });
        }
        return () -> {
            try {
                for (String form : forms) {
                    var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                            .POST(HttpRequest.BodyPublishers.ofString(form + "&delete=false", StandardCharsets.UTF_8))
                            .header("Content-Type", "application/x-www-form-urlencoded").build();
                    http.send(request, HttpResponse.BodyHandlers.ofString());
                }
            } finally {
                server.stop(0);
            }
        };
    }

    HttpResponse<String> performRaw(HttpRequest request) throws Exception {
        return newBrowser().perform(HttpRequest.newBuilder(request.uri())
                .timeout(request.timeout().orElse(Duration.ofSeconds(10)))
                .method(request.method(), request.bodyPublisher().orElse(HttpRequest.BodyPublishers.noBody()))
                .headers(request.headers().map().entrySet().stream()
                        .flatMap(entry -> entry.getValue().stream()
                                .map(value -> new String[]{entry.getKey(), value}))
                        .flatMap(Arrays::stream).toArray(String[]::new)));
    }

    /** Gateway call expected to be refused before routing, so there is no downstream access to await. */
    HttpResponse<String> gatewayGet(String path) throws Exception {
        return newBrowser().perform(HttpRequest.newBuilder(gatewayUri(path))
                .timeout(Duration.ofSeconds(10)).GET());
    }

    /** Authenticated call that is expected to be refused at the gateway entry, before proxying. */
    HttpResponse<String> getNoWait(Browser browser, String path) throws Exception {
        return getNoWait(browser, path, Map.of());
    }

    HttpResponse<String> getNoWait(Browser browser, String path, Map<String, String> headers)
            throws Exception {
        var builder = HttpRequest.newBuilder(gatewayUri(probe(path)))
                .timeout(Duration.ofSeconds(10)).GET();
        headers.forEach(builder::header);
        return browser.perform(builder);
    }

    HttpResponse<String> gatewayPost(String path, Map<String, String> headers, String body) throws Exception {
        var builder = HttpRequest.newBuilder(gatewayUri(path)).timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        headers.forEach(builder::header);
        return newBrowser().perform(builder);
    }

    HttpResponse<String> getWithHeaders(Browser browser, String path, Map<String, String> headers)
            throws Exception {
        String probed = probe(path);
        var builder = HttpRequest.newBuilder(gatewayUri(probed)).timeout(Duration.ofSeconds(10)).GET();
        headers.forEach(builder::header);
        return browser.perform(builder);
    }

    /** Direct user-service call, bypassing the gateway on purpose. */
    HttpResponse<String> directGet(Browser browser, String path, Map<String, String> headers)
            throws Exception {
        return directGetOn(userPort, browser, path, headers);
    }

    HttpResponse<String> directPost(Browser browser, String path, Map<String, String> headers,
                                    String body) throws Exception {
        return directPostOn(userPort, browser, path, headers, body);
    }

    HttpResponse<String> internalVerify(String sessionId, String caller, String credential)
            throws Exception {
        return internalVerify(sessionId, "/api/v1/users/me", caller, credential);
    }

    HttpResponse<String> internalVerify(String sessionId, String path, String caller, String credential)
            throws Exception {
        var headers = new java.util.LinkedHashMap<String, String>();
        headers.put("Content-Type", "application/json");
        if (caller != null) {
            headers.put("X-Internal-Service", caller);
        }
        if (credential != null) {
            headers.put("X-Internal-Credential", credential);
        }
        return directPost(newBrowser(), "/internal/v1/identity/verify", headers,
                JSON.writeValueAsString(Map.of("sessionId", sessionId, "path", path)));
    }

    URI userUri(String path) {
        return URI.create("http://127.0.0.1:" + userPort + path);
    }

    FixtureUser uniqueFixtureUser(String prefix, String role, String status) throws Exception {
        String account = prefix + fixtureCounter.incrementAndGet();
        var user = new FixtureUser(account, "fixture-secret-" + UUID.randomUUID(), role, status);
        createFixtureUser(user);
        return user;
    }

    void setStatus(String account, String status) throws Exception {
        try (var connection = connect();
             var statement = connection.prepareStatement(
                     "UPDATE user_account SET status = ? WHERE account = ?")) {
            statement.setString(1, status);
            statement.setString(2, account);
            assertThat(statement.executeUpdate()).isEqualTo(1);
        }
    }

    void setRole(String account, String role) throws Exception {
        try (var connection = connect();
             var statement = connection.prepareStatement(
                     "UPDATE user_account SET role = ? WHERE account = ?")) {
            statement.setString(1, role);
            statement.setString(2, account);
            assertThat(statement.executeUpdate()).isEqualTo(1);
        }
    }

    void bumpAuthEpoch(String account) throws Exception {
        try (var connection = connect();
             var statement = connection.prepareStatement(
                     "UPDATE user_account SET auth_epoch = auth_epoch + 1 WHERE account = ?")) {
            statement.setString(1, account);
            assertThat(statement.executeUpdate()).isEqualTo(1);
        }
    }

    long authEpoch(String account) throws Exception {
        try (var connection = connect();
             var statement = connection.prepareStatement(
                     "SELECT auth_epoch FROM user_account WHERE account = ?")) {
            statement.setString(1, account);
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getLong(1);
            }
        }
    }

    /** Restores an earlier authentication version, as a rolled-back fixture change would. */
    void setAuthEpoch(String account, long epoch) throws Exception {
        try (var connection = connect();
             var statement = connection.prepareStatement(
                     "UPDATE user_account SET auth_epoch = ? WHERE account = ?")) {
            statement.setLong(1, epoch);
            statement.setString(2, account);
            assertThat(statement.executeUpdate()).isEqualTo(1);
        }
    }

    String passwordHash(String account) throws Exception {
        try (var connection = connect();
             var statement = connection.prepareStatement(
                     "SELECT password_hash FROM user_account WHERE account = ?")) {
            statement.setString(1, account);
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getString(1);
            }
        }
    }

    /** Flattened audit rows, used to prove no credential or session material is persisted there. */
    String auditDump() throws Exception {
        var dump = new StringBuilder();
        try (var connection = connect();
             var statement = connection.createStatement();
             var rows = statement.executeQuery(
                     "SELECT userId, account, event, outcome, reason, requestId FROM auth_audit")) {
            while (rows.next()) {
                for (int column = 1; column <= 6; column++) {
                    dump.append(rows.getString(column)).append('|');
                }
                dump.append('\n');
            }
        }
        return dump.toString();
    }

    long auditCount(String event, String outcome, String account) throws Exception {
        try (var connection = connect();
             var statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM auth_audit WHERE event = ? AND outcome = ? AND account = ?")) {
            statement.setString(1, event);
            statement.setString(2, outcome);
            statement.setString(3, account);
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getLong(1);
            }
        }
    }

    Connection connect() throws Exception {
        return java.sql.DriverManager.getConnection(
                database.getJdbcUrl(), database.getUsername(), database.getPassword());
    }

    interface Credentials {
        String account();

        String password();
    }

    record Administrator(String account, String password) implements Credentials { }

    record FixtureUser(String account, String password, String role, String status) implements Credentials { }

    URI gatewayUri(String path) {
        return URI.create("http://127.0.0.1:" + gatewayPort + path);
    }

    private void awaitHealth(RunningApplication application, int port, boolean databaseAndRedis) throws Exception {
        await("management health on " + port, Duration.ofSeconds(90), () -> {
            var response = get(URI.create("http://127.0.0.1:" + port + "/actuator/health"));
            var health = JSON.readTree(response.body());
            if (response.statusCode() != 200 || !health.path("status").asText().equals("UP")) {
                return false;
            }
            if (databaseAndRedis) {
                assertThat(health.path("components").path("db").path("status").asText()).isEqualTo("UP");
                assertThat(health.path("components").path("redis").path("status").asText()).isEqualTo("UP");
            }
            System.out.println("AUTH_HTTP_HEALTH " + application.log().getFileName() + " " + response.body());
            return true;
        });
    }

    private void awaitDiscovery(GenericContainer<?> nacos, String service, int port) throws Exception {
        URI uri = URI.create("http://" + nacos.getHost() + ":" + nacos.getMappedPort(8848)
                + "/nacos/v3/client/ns/instance/list?serviceName=" + service + "&groupName=" + discoveryGroup);
        await("healthy Nacos registration for " + service, Duration.ofSeconds(45), () -> {
            var response = get(uri);
            var body = JSON.readTree(response.body());
            if (response.statusCode() == 200 && body.path("code").asInt(-1) == 0) {
                for (var instance : body.path("data")) {
                    if (instance.path("healthy").asBoolean() && instance.path("port").asInt() == port
                            && instance.path("ip").asText().equals("127.0.0.1")) {
                        System.out.println("AUTH_HTTP_DISCOVERY " + service + " port=" + port);
                        return true;
                    }
                }
            }
            return false;
        });
    }

    void awaitUserAccess(String method, String path, HttpResponse<String> response) throws Exception {
        String safePath = URI.create(path).getRawPath();
        int status = response.statusCode();
        String requestId = response.headers().firstValue("X-Request-ID").orElseThrow();
        await("downstream user access for " + safePath, Duration.ofSeconds(20), () -> {
            for (String service : List.of("user", "user-b")) {
                if (accessLogged(logs.resolve(service + "/access"), method, safePath, status, requestId)) {
                    System.out.println("AUTH_HTTP_DOWNSTREAM " + method + " " + safePath + " "
                            + status + " requestId=" + requestId + " instance=" + service);
                    return true;
                }
            }
            return false;
        });
    }

    private static boolean accessLogged(Path directory, String method, String safePath, int status,
                                        String requestId) throws IOException {
        if (!Files.isDirectory(directory)) {
            return false;
        }
        try (var files = Files.list(directory)) {
            for (var file : files.filter(Files::isRegularFile).toList()) {
                for (var line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    // Correlate this exact response without logging query values or cookies.
                    if (line.equals(method + " " + safePath + " " + status + " " + requestId)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private HttpResponse<String> get(URI uri) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(3)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private void await(String description, Duration timeout, CheckedCondition condition) throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        IOException lastConnectionFailure = null;
        while (System.nanoTime() < deadline) {
            for (var application : applications) {
                if (!application.log().getFileName().toString().startsWith("create-admin")) {
                    assertThat(application.process().isAlive()).as(application.output()).isTrue();
                }
            }
            try {
                if (condition.test()) {
                    return;
                }
            } catch (IOException unavailable) {
                lastConnectionFailure = unavailable;
            }
            TimeUnit.MILLISECONDS.sleep(200);
        }
        throw new AssertionError("Timed out waiting for " + description + "; logs: " + logs, lastConnectionFailure);
    }

    private <T extends AutoCloseable> T track(T resource) {
        resources.add(resource);
        return resource;
    }

    @Override
    public void close() throws Exception {
        if (redisConnectionFactory != null) {
            redisConnectionFactory.destroy();
        }
        Exception failure = null;
        for (var resource : resources.reversed()) {
            try {
                resource.close();
            } catch (Exception cleanupFailure) {
                if (failure == null) {
                    failure = cleanupFailure;
                } else {
                    failure.addSuppressed(cleanupFailure);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private static Path backendDirectory() {
        Path directory = Path.of(System.getProperty("basedir", ".")).toAbsolutePath().normalize();
        while (directory != null) {
            if (Files.isRegularFile(directory.resolve("byte-judge-gateway/pom.xml"))) {
                return directory;
            }
            directory = directory.getParent();
        }
        throw new IllegalStateException("Cannot locate backend root from the test working directory");
    }

    private static ServerSocket reservePort() throws IOException {
        return new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
    }

    private static String boundedJdbcUrl(String url) {
        return url + (url.contains("?") ? "&" : "?") + "socketTimeout=3000&connectTimeout=3000";
    }

    private static NacosPorts reserveNacosPorts() throws IOException {
        // Windows excludes several high ranges; choose a random low-range pair and prove BOTH ports
        // bind on loopback before Docker binds them.
        for (int attempt = 0; attempt < 400; attempt++) {
            int apiPort = java.util.concurrent.ThreadLocalRandom.current().nextInt(20_000, 45_000);
            ServerSocket api;
            try {
                api = new ServerSocket(apiPort, 1, InetAddress.getByName("127.0.0.1"));
            } catch (IOException occupiedApiPort) {
                continue;
            }
            try {
                var grpc = new ServerSocket(apiPort + 1000, 1, InetAddress.getByName("127.0.0.1"));
                return new NacosPorts(api, grpc);
            } catch (IOException occupiedGrpcPort) {
                api.close();
            }
        }
        throw new IOException("Cannot reserve an available Nacos API/gRPC host port pair");
    }

    private static PortBinding binding(int host, int container) {
        return new PortBinding(Ports.Binding.bindIpAndPort("127.0.0.1", host), new ExposedPort(container));
    }

    private record NacosPorts(ServerSocket api, ServerSocket grpc) implements AutoCloseable {
        @Override
        public void close() throws IOException {
            try (api; grpc) {
                // Release both reservations immediately before Docker binds the pair.
            }
        }
    }

    private record RunningApplication(Process process, Path log) implements AutoCloseable {
        String output() throws IOException {
            return Files.readString(log, StandardCharsets.UTF_8);
        }

        @Override
        public void close() throws InterruptedException {
            if (process.isAlive()) {
                process.destroy();
                if (!process.waitFor(10, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    if (!process.waitFor(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Application did not exit: " + log);
                    }
                }
            }
        }
    }

    /** Problem process, wire requests, and evidence against its isolated schema and logs. */
    final class ProblemDraftFixture {
        private int problemPort;
        private String problemDatabaseName;
        private String problemDatabasePassword;

        private ProblemDraftFixture() { }

        private void start() throws Exception {
            Path jar = backend.resolve("byte-judge-models/byte-judge-problem-model/target/"
                    + "byte-judge-problem-model-0.0.1-SNAPSHOT.jar");
            assertThat(jar).as("Build the problem executable JAR first: "
                    + "./mvnw.cmd -pl byte-judge-models/byte-judge-problem-model -am package -DskipTests")
                    .isRegularFile();
            createProblemDatabase();
            Files.createDirectories(artifactRoot());
            try (var port = reservePort(); var managementPort = reservePort()) {
                problemPort = port.getLocalPort();
                int problemHealthPort = managementPort.getLocalPort();
                port.close();
                managementPort.close();
                var overrides = new HashMap<String, String>();
                overrides.put("SPRING_DATASOURCE_URL", boundedJdbcUrl(problemJdbcUrl()));
                overrides.put("SPRING_DATASOURCE_USERNAME", problemDatabaseName);
                overrides.put("SPRING_DATASOURCE_PASSWORD", problemDatabasePassword);
                overrides.put("SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE", "3");
                overrides.put("SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT", "5000");
                overrides.put("SPRING_FLYWAY_ENABLED", "true");
                // The container bound must leave headroom above the 1 MiB business limit so
                // oversized uploads reach ArtifactRegistrationService and are audited as SIZE.
                overrides.put("SPRING_SERVLET_MULTIPART_MAX_FILE_SIZE", "8MB");
                overrides.put("SPRING_SERVLET_MULTIPART_MAX_REQUEST_SIZE", "16MB");
                overrides.put("BYTE_JUDGE_PROBLEM_WORKER_ID", "1");
                overrides.put("BYTE_JUDGE_PROBLEM_DATACENTER_ID", "0");
                overrides.put("BYTE_JUDGE_ARTIFACT_ROOT", artifactRoot().toString());
                // The problem service fails closed when the internal identity the submission
                // service presents for execution-material reads is absent; this fixture starts a
                // real problem JVM, so it has to supply one of its own.
                overrides.put("BYTE_JUDGE_INTERNAL_EXECUTION_MATERIAL_CREDENTIAL",
                        "execution-material-http-test-" + runId);
                overrides.put("BYTE_JUDGE_INTERNAL_HISTORICAL_PROBLEM_CREDENTIAL",
                        "historical-problem-http-test-" + runId);
                overrides.put("BYTE_JUDGE_INTERNAL_PRACTICE_STATUS_CREDENTIAL",
                        "practice-status-http-test-" + runId);
                overrides.put("MANAGEMENT_PORT", Integer.toString(problemHealthPort));
                var problem = launchJar("problem", jar,
                        webEnvironment(overrides, "problem", problemPort, problemHealthPort));
                awaitHealth(problem, problemHealthPort, true);
                awaitDiscovery(nacos, "byte-judge-problem-model", problemPort);
                System.out.println("PROBLEM_HTTP_READY port=" + problemPort
                        + " log=" + logs.resolve("problem.console.log"));
            }
        }

        private RunningApplication launchJar(String name, Path jar, Map<String, String> overrides)
                throws Exception {
            Path configHome = logs.resolve("homes/" + name);
            Files.createDirectories(configHome);
            Path arguments = logs.resolve(name + ".args");
            Files.writeString(arguments, "-Xmx320m\n-Dfile.encoding=UTF-8\n-Duser.home=\""
                    + configHome.toString().replace('\\', '/') + "\"\n-DJM.LOG.PATH=\""
                    + logs.resolve(name + "/nacos").toString().replace('\\', '/')
                    + "\"\n-jar\n\"" + jar.toString().replace('\\', '/') + "\"\n", StandardCharsets.UTF_8);
            Path output = logs.resolve(name + ".console.log");
            var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "@" + arguments).directory(logs.toFile()).redirectErrorStream(true).redirectOutput(output.toFile());
            var inherited = new HashMap<>(builder.environment());
            builder.environment().clear();
            for (String key : List.of("SystemRoot", "WINDIR", "ComSpec", "PATH", "PATHEXT", "TEMP", "TMP",
                    "USERPROFILE", "HOME", "APPDATA", "LOCALAPPDATA")) {
                if (inherited.containsKey(key)) {
                    builder.environment().put(key, inherited.get(key));
                }
            }
            builder.environment().putAll(environment);
            builder.environment().putAll(overrides);
            var application = new RunningApplication(builder.start(), output);
            applications.add(application);
            resources.add(application);
            return application;
        }

        private void createProblemDatabase() throws Exception {
            problemDatabaseName = "problem_http_test";
            problemDatabasePassword = UUID.randomUUID().toString();
            String rootUrl = "jdbc:mysql://" + database.getHost() + ":"
                    + database.getMappedPort(3306) + "/?connectionTimeZone=UTC";
            // Testcontainers sets the root password to the configured account password. The
            // problem service gets its own schema and a least-privilege account, never the
            // user service's account.
            try (var connection = java.sql.DriverManager.getConnection(
                    rootUrl, "root", database.getPassword());
                 var statement = connection.createStatement()) {
                statement.execute("CREATE DATABASE IF NOT EXISTS " + problemDatabaseName
                        + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
                statement.execute("CREATE USER IF NOT EXISTS '" + problemDatabaseName
                        + "'@'%' IDENTIFIED BY '" + problemDatabasePassword + "'");
                statement.execute("GRANT ALL PRIVILEGES ON " + problemDatabaseName
                        + ".* TO '" + problemDatabaseName + "'@'%'");
                statement.execute("FLUSH PRIVILEGES");
            }
        }

        private String problemJdbcUrl() {
            return "jdbc:mysql://" + database.getHost() + ":" + database.getMappedPort(3306)
                    + "/" + problemDatabaseName + "?connectionTimeZone=UTC";
        }

        Path artifactRoot() {
            return logs.resolve("artifacts");
        }

        String credential() {
            return environment.get("BYTE_JUDGE_INTERNAL_PROBLEM_CREDENTIAL");
        }

        Path applicationLog() {
            return logs.resolve("problem/application.log");
        }

        private URI problemUri(String path) {
            return URI.create("http://127.0.0.1:" + problemPort + path);
        }

        /** Gateway call whose upstream is the problem service, waited on through its access log. */
        HttpResponse<String> call(Browser browser, String method, String path,
                                  Map<String, String> headers, byte[] body, String contentType) throws Exception {
            String probed = probe(path);
            var response = send(browser, method, gatewayUri(probed), headers, body, contentType);
            awaitProblemAccess(method, probed, response);
            return response;
        }

        /** Gateway call expected to be refused before proxying. */
        HttpResponse<String> callNoWait(Browser browser, String method, String path,
                                        Map<String, String> headers, byte[] body, String contentType) throws Exception {
            return send(browser, method, gatewayUri(probe(path)), headers, body, contentType);
        }

        /** Direct problem-service call, bypassing the gateway on purpose. */
        HttpResponse<String> directCall(Browser browser, String method, String path,
                                       Map<String, String> headers, byte[] body, String contentType) throws Exception {
            return send(browser, method, problemUri(probe(path)), headers, body, contentType);
        }

        private HttpResponse<String> send(Browser browser, String method, URI uri,
                                          Map<String, String> headers, byte[] body, String contentType) throws Exception {
            var builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20))
                    .method(method, body == null
                            ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofByteArray(body));
            if (contentType != null) {
                builder.header("Content-Type", contentType);
            }
            headers.forEach(builder::header);
            return browser.perform(builder);
        }

        private void awaitProblemAccess(String method, String path, HttpResponse<String> response) throws Exception {
            String safePath = URI.create(path).getRawPath();
            int status = response.statusCode();
            if (!response.headers().firstValue("X-Request-ID").isPresent()) {
                throw new AssertionError("Problem response is missing X-Request-ID: " + response.body());
            }
            String requestId = response.headers().firstValue("X-Request-ID").orElseThrow();
            await("downstream problem access for " + safePath, Duration.ofSeconds(20),
                    () -> accessLogged(logs.resolve("problem/access"), method, safePath, status, requestId));
            System.out.println("PROBLEM_HTTP_DOWNSTREAM " + method + " " + safePath + " "
                    + status + " requestId=" + requestId);
        }

        private Connection connectProblem() throws Exception {
            return java.sql.DriverManager.getConnection(problemJdbcUrl(),
                    problemDatabaseName, problemDatabasePassword);
        }

        long auditCount(String event, String outcome, long problemId) throws Exception {
            try (var connection = connectProblem();
                 var statement = connection.prepareStatement(
                         "SELECT COUNT(*) FROM problem_audit WHERE event = ? AND outcome = ? AND problemId = ?")) {
                statement.setString(1, event);
                statement.setString(2, outcome);
                statement.setLong(3, problemId);
                try (var rows = statement.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    return rows.getLong(1);
                }
            }
        }

        String auditDump() throws Exception {
            var dump = new StringBuilder();
            try (var connection = connectProblem();
                 var statement = connection.createStatement();
                 var rows = statement.executeQuery(
                         "SELECT operatorId, operatorAccount, event, outcome, reason, problemId, requestId "
                                 + "FROM problem_audit")) {
                while (rows.next()) {
                    for (int column = 1; column <= 7; column++) {
                        dump.append(rows.getString(column)).append('|');
                    }
                    dump.append('\n');
                }
            }
            return dump.toString();
        }

        long artifactRowCount(long problemId) throws Exception {
            try (var connection = connectProblem();
                 var statement = connection.prepareStatement(
                         "SELECT COUNT(*) FROM problem_artifact WHERE problemId = ? AND isDelete = 0")) {
                statement.setLong(1, problemId);
                try (var rows = statement.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    return rows.getLong(1);
                }
            }
        }

        /** Builds a binary multipart body so file bytes and the 1 MiB bound stay exact. */
        MultipartBody multipart(String boundary, Map<String, String> fields, String fileField,
                                String fileName, byte[] fileContent) throws Exception {
            var out = new java.io.ByteArrayOutputStream();
            for (var field : fields.entrySet()) {
                out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\""
                        + field.getKey() + "\"\r\n\r\n" + field.getValue() + "\r\n")
                        .getBytes(StandardCharsets.UTF_8));
            }
            if (fileField != null) {
                out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\""
                        + fileField + "\"; filename=\"" + fileName + "\"\r\n"
                        + "Content-Type: application/octet-stream\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
                out.write(fileContent);
                out.write("\r\n".getBytes(StandardCharsets.UTF_8));
            }
            out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            return new MultipartBody(out.toByteArray(), "multipart/form-data; boundary=" + boundary);
        }

        record MultipartBody(byte[] bytes, String contentType) { }
    }

    @FunctionalInterface
    private interface CheckedCondition {
        boolean test() throws Exception;
    }
}
