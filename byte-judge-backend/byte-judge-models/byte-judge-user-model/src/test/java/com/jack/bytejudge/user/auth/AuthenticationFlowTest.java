package com.jack.bytejudge.user.auth;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.junit.jupiter.api.Test;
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
import java.net.ServerSocket;
import java.net.URI;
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

class AuthenticationFlowTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static AuthenticationSystem system;

    @org.junit.jupiter.api.BeforeAll
    static void startSystem() throws Exception {
        system = new AuthenticationSystem();
        system.start();
    }

    @org.junit.jupiter.api.AfterAll
    static void stopSystem() throws Exception {
        if (system != null) {
            system.close();
        }
    }

    @Test
    void anonymousBrowserObtainsCsrfTokenAndProtectedSessionCookieThroughGateway() throws Exception {
        var browser = system.newBrowser();
        var csrf = system.csrf(browser);
        assertBasicContract(csrf.response, "/api/v1/auth/csrf");

        var body = JSON.readTree(csrf.response.body());
        assertThat(body.path("code").asInt(-1)).isZero();
        assertThat(body.path("data").path("headerName").asText()).isEqualTo("X-CSRF-TOKEN");
        assertThat(body.path("data").path("token").asText()).isNotBlank();
        assertSessionCookie(csrf.response, browser);
    }

    @Test
    void administratorLogsInThroughGatewayAndSessionIdRotates() throws Exception {
        var browser = system.newBrowser();
        var preLogin = system.csrf(browser);
        String anonymousSession = sessionCookieValue(browser);

        var login = system.login(browser, preLogin, system.administrator);

        assertThat(login.response.statusCode()).as("login response: %s", login.response.body()).isEqualTo(200);
        var body = JSON.readTree(login.response.body());
        assertThat(body.path("code").asInt(-1)).isZero();
        assertThat(body.path("data").path("userId").asText()).matches("\\d+");
        assertThat(body.path("data").path("account").asText()).isEqualTo("http_admin");
        assertThat(body.path("data").path("role").asText()).isEqualTo("admin");
        assertBasicContract(login.response, "/api/v1/auth/login");
        assertSessionCookie(login.response, browser);
        assertThat(sessionCookieValue(browser)).isNotEqualTo(anonymousSession)
                .as("login must rotate the session identifier");

        var identity = system.get(browser, "/api/v1/users/me");
        assertThat(identity.statusCode()).as(identity.body()).isEqualTo(200);
        var identityBody = JSON.readTree(identity.body());
        assertThat(identityBody.path("code").asInt(-1)).isZero();
        assertThat(identityBody.path("data").path("account").asText()).isEqualTo("http_admin");
        assertThat(identityBody.path("data").path("role").asText()).isEqualTo("admin");
        assertThat(identityBody.path("data").size()).as("identity must expose only the safe whitelist").isEqualTo(3);
        assertThat(identity.body()).doesNotContain("password");

        var preLoginBrowser = system.browserWithSession(anonymousSession);
        var stale = system.getNoWait(preLoginBrowser, "/api/v1/users/me");
        assertThat(stale.statusCode()).as("the pre-login session id must not carry the logged-in identity")
                .isEqualTo(401);
    }

    @Test
    void logoutEndsOnlyTheCurrentSessionAndClearsItsCredentials() throws Exception {
        var first = system.newBrowser();
        assertThat(system.login(first, system.csrf(first), system.administrator).response.statusCode()).isEqualTo(200);
        var second = system.newBrowser();
        assertThat(system.login(second, system.csrf(second), system.administrator).response.statusCode()).isEqualTo(200);

        String revokedSession = sessionCookieValue(first);
        var token = system.csrf(first);
        var logout = system.logout(first, token);

        assertThat(logout.statusCode()).as(logout.body()).isEqualTo(200);
        var body = JSON.readTree(logout.body());
        assertThat(body.path("code").asInt(-1)).isZero();
        assertThat(body.path("data").isNull()).as("logout returns no data").isTrue();
        assertBasicContract(logout, "/api/v1/auth/logout");
        var sessionCookies = logout.headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("BJSESSION=")).toList();
        assertThat(sessionCookies).as("logout must expire the session cookie exactly once").hasSize(1);
        assertThat(sessionCookies.getFirst().toLowerCase(Locale.ROOT))
                .contains("max-age=0", "path=/", "httponly");
        assertThat(first.hasCookie("BJSESSION")).isFalse();

        var staleIdentity = system.getNoWait(system.browserWithSession(revokedSession), "/api/v1/users/me");
        assertThat(staleIdentity.statusCode()).as("the revoked cookie must not reach the identity").isEqualTo(401);

        var survivingIdentity = system.get(second, "/api/v1/users/me");
        assertThat(survivingIdentity.statusCode()).as("logout revokes only the current session").isEqualTo(200);
        assertThat(JSON.readTree(survivingIdentity.body()).path("data").path("account").asText())
                .isEqualTo(system.administrator.account());

        var replayedToken = system.logout(system.browserWithSession(revokedSession), token);
        assertThat(replayedToken.statusCode()).as("the pre-logout CSRF token must be cleared").isEqualTo(403);
        assertThat(JSON.readTree(replayedToken.body()).path("code").asInt(-1)).isEqualTo(40301);

        // A fresh token for the now-anonymous browser allows a legitimate login again.
        var relogin = system.login(first, system.csrf(first), system.administrator);
        assertThat(relogin.response.statusCode()).as(relogin.response.body()).isEqualTo(200);
    }

    @Test
    void ordinaryUserSignsInWithTheRoleStoredInTheDatabase() throws Exception {
        var browser = system.newBrowser();
        var login = system.login(browser, system.csrf(browser), system.ordinaryUser);

        assertThat(login.response.statusCode()).as(login.response.body()).isEqualTo(200);
        var data = JSON.readTree(login.response.body()).path("data");
        assertThat(data.path("account").asText()).isEqualTo(system.ordinaryUser.account());
        assertThat(data.path("role").asText()).as("the role comes from the database").isEqualTo("user");

        var identity = system.get(browser, "/api/v1/users/me");
        assertThat(identity.statusCode()).as(identity.body()).isEqualTo(200);
        assertThat(JSON.readTree(identity.body()).path("data").path("role").asText()).isEqualTo("user");
    }

    @Test
    void disabledAccountIsRejectedOnlyAfterItsPasswordVerifies() throws Exception {
        var browser = system.newBrowser();
        var rejected = system.login(browser, system.csrf(browser), system.disabledUser);

        assertThat(rejected.response.statusCode()).as(rejected.response.body()).isEqualTo(403);
        assertThat(JSON.readTree(rejected.response.body()).path("code").asInt(-1)).isEqualTo(40302);
        assertThat(system.getNoWait(browser, "/api/v1/users/me").statusCode()).isEqualTo(401);

        var wrongPasswordBrowser = system.newBrowser();
        var wrongPassword = system.login(wrongPasswordBrowser, system.csrf(wrongPasswordBrowser),
                new AuthenticationSystem.FixtureUser(system.disabledUser.account(), "wrong-" + UUID.randomUUID(),
                        system.disabledUser.role(), system.disabledUser.status()));
        assertThat(wrongPassword.response.statusCode()).as("a disabled account must not reveal its state")
                .isEqualTo(401);
    }

    @Test
    void nonexistentAccountAndWrongPasswordProduceTheSameRejection() throws Exception {
        var wrongPasswordBrowser = system.newBrowser();
        var wrongPassword = system.login(wrongPasswordBrowser, system.csrf(wrongPasswordBrowser),
                new AuthenticationSystem.FixtureUser(system.administrator.account(),
                        "wrong-" + UUID.randomUUID(), "admin", "normal"));
        var unknownBrowser = system.newBrowser();
        var unknown = system.login(unknownBrowser, system.csrf(unknownBrowser),
                new AuthenticationSystem.FixtureUser("no_such_account", system.administrator.password(),
                        "user", "normal"));

        assertThat(wrongPassword.response.statusCode()).isEqualTo(401);
        assertThat(unknown.response.statusCode()).isEqualTo(401);
        var wrongBody = JSON.readTree(wrongPassword.response.body());
        var unknownBody = JSON.readTree(unknown.response.body());
        assertThat(wrongBody.path("code").asInt(-1)).isEqualTo(40101);
        assertThat(unknownBody.path("code").asInt(-1)).isEqualTo(40101);
        assertThat(wrongBody.path("message").asText())
                .as("the rejection must not distinguish the two failure causes")
                .isEqualTo(unknownBody.path("message").asText());
        assertThat(wrongBody.path("data").isNull()).isTrue();
        assertThat(wrongPasswordBrowser.hasCookie("BJSESSION")).isTrue();
        assertThat(system.getNoWait(wrongPasswordBrowser, "/api/v1/users/me").statusCode()).isEqualTo(401);
    }

    @Test
    void alreadyAuthenticatedBrowserMustLogOutBeforeSigningInAgain() throws Exception {
        var browser = system.newBrowser();
        assertThat(system.login(browser, system.csrf(browser), system.administrator).response.statusCode())
                .isEqualTo(200);

        var secondLogin = system.login(browser, system.csrf(browser), system.ordinaryUser);

        assertThat(secondLogin.response.statusCode()).as(secondLogin.response.body()).isEqualTo(409);
        assertThat(JSON.readTree(secondLogin.response.body()).path("code").asInt(-1)).isEqualTo(40900);
        assertThat(JSON.readTree(system.get(browser, "/api/v1/users/me").body()).path("data").path("account").asText())
                .isEqualTo(system.administrator.account());
    }

    @Test
    void anonymousOrCsrfUnprotectedCallsAreRejectedWithUnifiedErrors() throws Exception {
        var anonymousIdentity = system.getNoWait(system.newBrowser(), "/api/v1/users/me");
        assertThat(anonymousIdentity.statusCode()).isEqualTo(401);
        assertThat(JSON.readTree(anonymousIdentity.body()).path("code").asInt(-1)).isEqualTo(40100);
        assertBasicContract(anonymousIdentity, "/api/v1/users/me");

        var browser = system.newBrowser();
        var token = system.csrf(browser);
        var missingCsrf = system.post(browser, "/api/v1/auth/login", "application/json", null, null,
                system.loginBody(system.administrator));
        assertThat(missingCsrf.statusCode()).as(missingCsrf.body()).isEqualTo(403);
        assertThat(JSON.readTree(missingCsrf.body()).path("code").asInt(-1)).isEqualTo(40301);
        assertBasicContract(missingCsrf, "/api/v1/auth/login");

        var wrongCsrf = system.post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), "invalid-" + UUID.randomUUID(), system.loginBody(system.administrator));
        assertThat(wrongCsrf.statusCode()).as(wrongCsrf.body()).isEqualTo(403);
        assertThat(JSON.readTree(wrongCsrf.body()).path("code").asInt(-1)).isEqualTo(40301);

        var anonymousLogout = system.post(browser, "/api/v1/auth/logout", null,
                token.headerName(), token.token(), "");
        assertThat(anonymousLogout.statusCode()).as(anonymousLogout.body()).isEqualTo(401);
        assertThat(JSON.readTree(anonymousLogout.body()).path("code").asInt(-1)).isEqualTo(40100);
    }

    @Test
    void malformedOrUnsupportedLoginRequestsAreRejectedAtTheProtocolBoundary() throws Exception {
        var browser = system.newBrowser();
        var token = system.csrf(browser);

        assertLoginError(system.post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), token.token(), "{\"account\":\"http_admin\"}"), 400, 40000, browser);
        assertLoginError(system.post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), token.token(), system.loginBody(system.administrator, "{\"role\":\"admin\"}")),
                400, 40000, browser);
        assertLoginError(system.post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), token.token(), "{\"account\":\"http_admin\",\"account\":\"http_admin\","
                        + "\"password\":\"" + system.administrator.password() + "\"}"), 400, 40000, browser);
        assertLoginError(system.post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), token.token(), "{\"account\":12345,\"password\":\""
                        + system.administrator.password() + "\"}"), 400, 40000, browser);
        assertLoginError(system.post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), token.token(), system.loginBody(system.administrator) + "{}"),
                400, 40000, browser);
        assertLoginError(system.login(browser, token, new AuthenticationSystem.FixtureUser("ab",
                system.administrator.password(), "user", "normal")).response, 400, 40000, browser);
        assertLoginError(system.login(browser, token, new AuthenticationSystem.FixtureUser("http_admin",
                "short", "admin", "normal")).response, 400, 40000, browser);
        assertLoginError(system.post(browser, "/api/v1/auth/login", "text/plain",
                token.headerName(), token.token(), system.loginBody(system.administrator)),
                415, 41500, browser);
        assertLoginError(system.get(browser, "/api/v1/auth/login"), 405, 40500, browser);
        assertLoginError(system.get(browser, "/api/v1/auth/unknown"), 404, 40400, browser);
    }

    @Test
    void requestLogCarriesTheCorrelationIdAndNoCredentials() throws Exception {
        var browser = system.newBrowser();
        var login = system.login(browser, system.csrf(browser), system.administrator);
        assertThat(login.response.statusCode()).isEqualTo(200);

        String requestId = login.response.headers().firstValue("X-Request-ID").orElseThrow();
        assertThat(JSON.readTree(login.response.body()).path("requestId").asText())
                .as("the body and header share one correlation id")
                .isEqualTo(requestId);
        assertThat(requestId).matches("[A-Za-z0-9_-]{1,64}");

        system.awaitUserLog("requestId=" + requestId);
        var userLog = system.userLog();
        assertThat(userLog).contains("method=POST");
        assertThat(userLog).as("request logs never contain credentials").doesNotContain(
                system.administrator.password(), system.ordinaryUser.password());

        var protectedResponse = system.get(browser, "/api/v1/admin/users/me");
        String protectedRequestId = protectedResponse.headers().firstValue("X-Request-ID").orElseThrow();
        assertThat(protectedResponse.statusCode()).isEqualTo(200);
        system.awaitUserApplicationLog("requestId=" + protectedRequestId);
        system.awaitGatewayApplicationLog("requestId=" + protectedRequestId);
        String csrfToken = system.csrf(browser).token();
        for (Path log : List.of(system.userConsoleLog(), system.userApplicationLog(),
                system.gatewayApplicationLog())) {
            assertThat(Files.readString(log, StandardCharsets.UTF_8))
                    .as("internal verification must not log secrets: " + log)
                    .doesNotContain(system.internalCredential, sessionCookieValue(browser),
                            csrfToken, system.administrator.password());
        }
    }

    @Test
    void requiredNacosConfigurationControlsIngressAndStructuredLogs() throws Exception {
        String clientSupplied = "client-" + UUID.randomUUID();
        var response = system.getWithHeaders(system.newBrowser(), "/api/v1/auth/csrf",
                Map.of("X-Request-ID", clientSupplied));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        String requestId = response.headers().firstValue("X-Request-ID").orElseThrow();

        assertThat(requestId).as("the ingress service must not trust a client-supplied correlation id")
                .isNotEqualTo(clientSupplied).matches("[A-Za-z0-9_-]{1,64}");
        system.awaitUserApplicationLog("requestId=" + requestId);
        // These client-side lines can only come from the imported Nacos documents. A server-side
        // console, or the fact that Nacos is running, is not accepted as evidence.
        system.awaitGatewayApplicationLog("request correlation configured ingress=true");
        system.awaitUserApplicationLog("request correlation configured ingress=false");
        system.awaitGatewayApplicationLog("[service=gateway]");
        system.awaitUserApplicationLog("[service=user]");

        String upstreamId = "upstream-" + UUID.randomUUID();
        var direct = system.directGet(system.newBrowser(), "/api/v1/auth/csrf",
                Map.of("X-Request-ID", upstreamId));
        assertThat(direct.headers().firstValue("X-Request-ID"))
                .as("the non-ingress service accepts one well-formed upstream correlation id")
                .contains(upstreamId);
    }

    @Test
    void concurrentRequestsKeepTheirOwnCorrelationId() throws Exception {
        int count = 8;
        var start = new java.util.concurrent.CountDownLatch(1);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(count);
        try {
            var futures = new ArrayList<java.util.concurrent.Future<ConcurrentProbe>>();
            for (int index = 0; index < count; index++) {
                String path = "/api/v1/auth/concurrent-" + UUID.randomUUID();
                futures.add(executor.submit(() -> {
                    start.await();
                    var response = system.getWithHeaders(system.newBrowser(), path, Map.of());
                    return new ConcurrentProbe(path, response.headers().firstValue("X-Request-ID").orElseThrow(),
                            response.statusCode());
                }));
            }
            start.countDown();
            var probes = new ArrayList<ConcurrentProbe>();
            for (var future : futures) {
                probes.add(future.get(30, TimeUnit.SECONDS));
            }
            assertThat(probes).extracting(ConcurrentProbe::requestId).doesNotHaveDuplicates();

            for (var probe : probes) {
                system.awaitUserApplicationLog("requestId=" + probe.requestId());
            }
            for (var probe : probes) {
                system.awaitUserApplicationLog("completedRequestId=" + probe.requestId());
                assertThat(probe.status()).isEqualTo(404);
            }
            var lines = Files.readAllLines(system.userApplicationLog(), StandardCharsets.UTF_8);
            var gatewayLines = Files.readAllLines(system.gatewayApplicationLog(), StandardCharsets.UTF_8);
            for (var probe : probes) {
                for (var serviceLines : List.of(lines, gatewayLines)) {
                    assertThat(serviceLines.stream().filter(line -> line.contains("http requestId=" + probe.requestId())
                                    && line.contains("path=" + probe.path())).toList())
                            .as("MDC and response ID agree for the same real request in both services")
                            .singleElement().asString().contains("[requestId=" + probe.requestId() + "]");
                }
                assertThat(lines.stream().filter(line -> line.contains("completedRequestId=" + probe.requestId()))
                        .toList()).as("MDC is cleared after the real servlet filter chain")
                        .singleElement().asString().contains("[requestId=none]", "remainingMdc=empty");
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void missingRequiredNacosConfigurationStopsStartupWithoutInsecureDefaults() throws Exception {
        system.removeUserConfig();
        try {
            var result = system.startProbe(Map.of(), Duration.ofSeconds(60));
            assertThat(result.exitCode()).as(result.output()).isNotZero();
            assertThat(result.output())
                    .as("the missing required value must be named, and no insecure default may be used")
                    .contains("byte-judge.web.ingress")
                    .doesNotContain("Started UserApplication");
        } finally {
            system.restoreUserConfig();
        }
    }

    @Test
    void unreachableNacosStopsStartupInsteadOfSilentlyUsingDefaults() throws Exception {
        int closedPort;
        try (var socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        var result = system.startProbe(Map.of(
                "NACOS_SERVER_ADDR", "127.0.0.1:" + closedPort,
                "SPRING_CLOUD_NACOS_CONFIG_TIMEOUT", "1000"), Duration.ofSeconds(60));
        assertThat(result.exitCode()).as(result.output()).isNotZero();
        assertThat(result.output()).contains("byte-judge.web.ingress")
                .doesNotContain("Started UserApplication");
    }

    private record ConcurrentProbe(String path, String requestId, int status) { }

    @Test
    void administratorQueriesOnlyTheSafeIdentityAtTheMinimalAdminEntry() throws Exception {
        var browser = system.newBrowser();
        assertThat(system.login(browser, system.csrf(browser), system.administrator).response.statusCode())
                .isEqualTo(200);

        var response = system.get(browser, "/api/v1/admin/users/me");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        var body = JSON.readTree(response.body());
        assertThat(body.path("code").asInt(-1)).isZero();
        var data = body.path("data");
        assertThat(data.path("account").asText()).isEqualTo("http_admin");
        assertThat(data.path("role").asText()).isEqualTo("admin");
        assertThat(data.size()).as("the admin identity exposes only the safe whitelist").isEqualTo(3);
        assertBasicContract(response, "/api/v1/admin/users/me");
        assertThat(response.body()).doesNotContain("password", "authEpoch", "auth_epoch", "status");
    }

    @Test
    void roleMatrixProtectsTheAdministrativeIdentityThroughGateway() throws Exception {
        var anonymous = system.newBrowser();
        assertThat(system.getNoWait(anonymous, "/api/v1/users/me").statusCode()).isEqualTo(401);
        var anonymousAdmin = system.getNoWait(system.newBrowser(), "/api/v1/admin/users/me");
        assertThat(anonymousAdmin.statusCode()).as(anonymousAdmin.body()).isEqualTo(401);
        assertThat(JSON.readTree(anonymousAdmin.body()).path("code").asInt(-1)).isEqualTo(40100);
        assertBasicContract(anonymousAdmin, "/api/v1/admin/users/me");

        var ordinary = system.newBrowser();
        assertThat(system.login(ordinary, system.csrf(ordinary), system.ordinaryUser).response.statusCode())
                .isEqualTo(200);
        assertThat(system.get(ordinary, "/api/v1/users/me").statusCode()).isEqualTo(200);
        var forbidden = system.getNoWait(ordinary, "/api/v1/admin/users/me");
        assertThat(forbidden.statusCode()).as(forbidden.body()).isEqualTo(403);
        assertThat(JSON.readTree(forbidden.body()).path("code").asInt(-1)).isEqualTo(40300);
        assertThat(JSON.readTree(forbidden.body()).path("data").isNull()).isTrue();
        assertBasicContract(forbidden, "/api/v1/admin/users/me");

        var administrator = system.newBrowser();
        assertThat(system.login(administrator, system.csrf(administrator), system.administrator).response
                .statusCode()).isEqualTo(200);
        assertThat(system.get(administrator, "/api/v1/admin/users/me").statusCode()).isEqualTo(200);
    }

    @Test
    void forgedIdentityInternalAndForwardingHeadersNeverGrantAdministrativeAccess() throws Exception {
        var forged = new java.util.LinkedHashMap<String, String>();
        forged.put("X-User-Id", "1");
        forged.put("X-User-Account", "http_admin");
        forged.put("X-User-Role", "admin");
        forged.put("X-Internal-Service", "gateway");
        forged.put("X-Internal-Credential", system.internalCredential);
        forged.put("Forwarded", "for=203.0.113.7");
        forged.put("X-Forwarded-For", "203.0.113.7");
        forged.put("X-Forwarded-Proto", "https");

        var anonymous = system.getWithHeaders(system.newBrowser(), "/api/v1/admin/users/me", forged);
        assertThat(anonymous.statusCode()).as(anonymous.body()).isEqualTo(401);

        var ordinary = system.newBrowser();
        assertThat(system.login(ordinary, system.csrf(ordinary), system.ordinaryUser).response.statusCode())
                .isEqualTo(200);
        var denied = system.getWithHeaders(ordinary, "/api/v1/admin/users/me", forged);
        assertThat(denied.statusCode()).as(denied.body()).isEqualTo(403);
        assertThat(JSON.readTree(denied.body()).path("code").asInt(-1)).isEqualTo(40300);

        var ownIdentity = system.getWithHeaders(ordinary, "/api/v1/users/me", forged);
        assertThat(ownIdentity.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(ownIdentity.body()).path("data").path("role").asText())
                .as("forged headers must not replace the authenticated role").isEqualTo("user");
    }

    @Test
    void changedStatusAndEpochRejectTheNextProtectedRequestAndDoNotReviveSessions() throws Exception {
        var disabledLater = system.uniqueFixtureUser("sts", "user", "normal");
        var browser = system.newBrowser();
        assertThat(system.login(browser, system.csrf(browser), disabledLater).response.statusCode()).isEqualTo(200);
        assertThat(system.get(browser, "/api/v1/users/me").statusCode()).isEqualTo(200);

        system.setStatus(disabledLater.account(), "disabled");
        var rejected = system.getNoWait(browser, "/api/v1/users/me");
        assertThat(rejected.statusCode()).as("disabled status takes effect on the next protected request")
                .isEqualTo(401);
        assertThat(JSON.readTree(rejected.body()).path("code").asInt(-1)).isEqualTo(40100);

        system.setStatus(disabledLater.account(), "normal");
        assertThat(system.getNoWait(browser, "/api/v1/users/me").statusCode())
                .as("re-enabling cannot revive the already invalidated session").isEqualTo(401);

        var epochChanged = system.uniqueFixtureUser("epo", "user", "normal");
        var second = system.newBrowser();
        assertThat(system.login(second, system.csrf(second), epochChanged).response.statusCode()).isEqualTo(200);
        assertThat(system.get(second, "/api/v1/users/me").statusCode()).isEqualTo(200);
        system.bumpAuthEpoch(epochChanged.account());
        var stale = system.getNoWait(second, "/api/v1/users/me");
        assertThat(stale.statusCode()).as("an authEpoch change rejects the stale identity").isEqualTo(401);

        assertThat(system.login(second, system.csrf(second), epochChanged).response.statusCode())
                .as("a fresh login uses the new authoritative epoch").isEqualTo(200);
        assertThat(system.get(second, "/api/v1/users/me").statusCode()).isEqualTo(200);
    }

    @Test
    void directUserServiceDoesNotBypassSessionRoleOrCsrfChecks() throws Exception {
        var ordinary = system.newBrowser();
        assertThat(system.login(ordinary, system.csrf(ordinary), system.ordinaryUser).response.statusCode())
                .isEqualTo(200);

        var directAdmin = system.directGet(ordinary, "/api/v1/admin/users/me", Map.of());
        assertThat(directAdmin.statusCode()).as("the user service independently enforces the role")
                .isEqualTo(403);
        assertThat(system.directGet(ordinary, "/api/v1/users/me", Map.of()).statusCode()).isEqualTo(200);

        var forged = Map.of("X-User-Id", "1", "X-User-Account", "http_admin", "X-User-Role", "admin",
                "X-Internal-Credential", system.internalCredential);
        assertThat(system.directGet(system.newBrowser(), "/api/v1/admin/users/me", forged).statusCode())
                .as("identity headers never replace a session").isEqualTo(401);

        var noCsrf = system.directPost(ordinary, "/api/v1/auth/logout",
                Map.of("Content-Type", "application/json"), "");
        assertThat(noCsrf.statusCode()).as("CSRF is enforced at the owner, not only at the gateway")
                .isEqualTo(403);
        assertThat(JSON.readTree(noCsrf.body()).path("code").asInt(-1)).isEqualTo(40301);

        var administrator = system.newBrowser();
        assertThat(system.login(administrator, system.csrf(administrator), system.administrator).response
                .statusCode()).isEqualTo(200);
        assertThat(system.directGet(administrator, "/api/v1/admin/users/me", Map.of()).statusCode()).isEqualTo(200);
    }

    @Test
    void directUserServiceRevalidatesDisabledAccountsAndEpochWithoutGatewayHelp() throws Exception {
        var disabledLater = system.uniqueFixtureUser("dirst", "user", "normal");
        var browser = system.newBrowser();
        assertThat(system.login(browser, system.csrf(browser), disabledLater).response.statusCode()).isEqualTo(200);
        assertThat(system.directGet(browser, "/api/v1/users/me", Map.of()).statusCode()).isEqualTo(200);
        system.setStatus(disabledLater.account(), "disabled");
        assertThat(system.directGet(browser, "/api/v1/users/me", Map.of()).statusCode())
                .as("the owner checks disabled status on the next direct request").isEqualTo(401);
        system.setStatus(disabledLater.account(), "normal");
        assertThat(system.directGet(browser, "/api/v1/users/me", Map.of()).statusCode())
                .as("restoring status cannot revive the invalidated direct session").isEqualTo(401);

        var changedEpoch = system.uniqueFixtureUser("direp", "admin", "normal");
        var administrator = system.newBrowser();
        assertThat(system.login(administrator, system.csrf(administrator), changedEpoch).response.statusCode())
                .isEqualTo(200);
        system.bumpAuthEpoch(changedEpoch.account());
        assertThat(system.directGet(administrator, "/api/v1/admin/users/me", Map.of()).statusCode())
                .as("the owner independently rejects an old authEpoch").isEqualTo(401);
    }

    @Test
    void encodedProtectedPathsCannotBypassLiveStateChecks() throws Exception {
        for (String path : List.of("/api/v1/%61dmin/users/me", "/api/v1/users/%6de")) {
            var account = system.uniqueFixtureUser("enc", "admin", "normal");
            var directBrowser = system.newBrowser();
            var gatewayBrowser = system.newBrowser();
            assertThat(system.login(directBrowser, system.csrf(directBrowser), account).response.statusCode())
                    .isEqualTo(200);
            assertThat(system.login(gatewayBrowser, system.csrf(gatewayBrowser), account).response.statusCode())
                    .isEqualTo(200);
            assertThat(system.directGet(directBrowser, path, Map.of()).statusCode())
                    .as("the encoded alias reaches the same authenticated endpoint: " + path).isEqualTo(200);
            system.setStatus(account.account(), "disabled");
            assertThat(system.directGet(directBrowser, path, Map.of()).statusCode())
                    .as("encoded aliases must revalidate the direct session: " + path).isEqualTo(401);
            assertThat(system.getNoWait(gatewayBrowser, path).statusCode())
                    .as("encoded aliases must revalidate at the gateway: " + path).isEqualTo(401);
        }
    }

    @Test
    void changedRoleRevokesGatewayAndDirectSessionsImmediately() throws Exception {
        var account = system.uniqueFixtureUser("role", "admin", "normal");
        var gatewayBrowser = system.newBrowser();
        var directBrowser = system.newBrowser();
        assertThat(system.login(gatewayBrowser, system.csrf(gatewayBrowser), account).response.statusCode())
                .isEqualTo(200);
        assertThat(system.login(directBrowser, system.csrf(directBrowser), account).response.statusCode())
                .isEqualTo(200);
        system.setRole(account.account(), "user");
        assertThat(system.getNoWait(gatewayBrowser, "/api/v1/admin/users/me").statusCode())
                .as("the gateway rejects a session with a stale role").isEqualTo(401);
        assertThat(system.directGet(directBrowser, "/api/v1/admin/users/me", Map.of()).statusCode())
                .as("the owner checks the separate direct session independently").isEqualTo(401);
        var fresh = system.newBrowser();
        assertThat(system.login(fresh, system.csrf(fresh), account).response.statusCode()).isEqualTo(200);
        assertThat(system.getNoWait(fresh, "/api/v1/admin/users/me").statusCode())
                .as("fresh authentication carries the current user role").isEqualTo(403);
    }

    @Test
    void internalVerificationRequiresItsOwnServiceIdentityAndIgnoresBrowserAuthorization() throws Exception {
        var administrator = system.newBrowser();
        assertThat(system.login(administrator, system.csrf(administrator), system.administrator).response
                .statusCode()).isEqualTo(200);
        String administratorSession = sessionCookieValue(administrator);

        var verified = system.internalVerify(administratorSession, "gateway", system.internalCredential);
        assertThat(verified.statusCode()).as(verified.body()).isEqualTo(200);
        var data = JSON.readTree(verified.body()).path("data");
        assertThat(data.path("role").asText()).isEqualTo("admin");
        assertThat(data.path("account").asText()).isEqualTo("http_admin");
        assertThat(data.size()).isEqualTo(3);

        var ordinary = system.newBrowser();
        assertThat(system.login(ordinary, system.csrf(ordinary), system.ordinaryUser).response.statusCode())
                .isEqualTo(200);
        var ordinaryVerified = system.internalVerify(sessionCookieValue(ordinary), "gateway",
                system.internalCredential);
        assertThat(JSON.readTree(ordinaryVerified.body()).path("data").path("role").asText())
                .as("the gateway receives the authoritative role").isEqualTo("user");
        assertThat(system.internalVerify(sessionCookieValue(ordinary), "/api/v1/admin/users/me",
                "gateway", system.internalCredential).statusCode())
                .as("the user service independently refuses an administrative target for a normal role")
                .isEqualTo(403);

        assertThat(system.internalVerify(administratorSession, "gateway", "forged-" + UUID.randomUUID())
                .statusCode()).isEqualTo(403);
        assertThat(system.internalVerify(administratorSession, "some-browser", system.internalCredential)
                .statusCode()).isEqualTo(403);
        assertThat(system.internalVerify(administratorSession, null, null).statusCode()).isEqualTo(403);
        assertThat(system.internalVerify("no-such-session", "gateway", system.internalCredential).statusCode())
                .isEqualTo(401);

        var browserAuthorized = system.directPost(administrator, "/internal/v1/identity/verify",
                Map.of("Content-Type", "application/json"),
                JSON.writeValueAsString(Map.of("sessionId", administratorSession)));
        assertThat(browserAuthorized.statusCode())
                .as("a valid administrator session cannot authorize the internal interface")
                .isEqualTo(403);
    }

    @Test
    void publicGatewayDoesNotExposeInternalOrManagementPaths() throws Exception {
        assertThat(system.gatewayGet("/internal/v1/identity/verify").statusCode()).isEqualTo(404);
        assertThat(system.gatewayPost("/internal/v1/identity/verify",
                Map.of("Content-Type", "application/json", "X-Internal-Service", "gateway",
                        "X-Internal-Credential", system.internalCredential),
                JSON.writeValueAsString(Map.of("sessionId", "anything"))).statusCode())
                .as("forged internal credentials do not make the internal path public").isEqualTo(404);
        assertThat(system.gatewayGet("/actuator/health").statusCode())
                .as("management endpoints stay on the separate management port").isEqualTo(404);
    }

    @Test
    void auditPersistsAuthenticationAndPermissionFactsWithoutCredentialMaterial() throws Exception {
        var ordinary = system.uniqueFixtureUser("aud", "user", "normal");
        var ordinaryBrowser = system.newBrowser();
        assertThat(system.login(ordinaryBrowser, system.csrf(ordinaryBrowser), ordinary).response.statusCode())
                .isEqualTo(200);
        assertThat(system.getNoWait(ordinaryBrowser, "/api/v1/admin/users/me").statusCode()).isEqualTo(403);
        String ordinarySession = sessionCookieValue(ordinaryBrowser);

        var wrongPasswordBrowser = system.newBrowser();
        var wrongPassword = system.login(wrongPasswordBrowser, system.csrf(wrongPasswordBrowser),
                new AuthenticationSystem.FixtureUser(ordinary.account(), "wrong-" + UUID.randomUUID(),
                        "user", "normal"));
        assertThat(wrongPassword.response.statusCode()).isEqualTo(401);

        var disabled = system.uniqueFixtureUser("audd", "user", "disabled");
        var disabledBrowser = system.newBrowser();
        var disabledLogin = system.login(disabledBrowser, system.csrf(disabledBrowser), disabled);
        assertThat(disabledLogin.response.statusCode()).isEqualTo(403);

        var revalidated = system.uniqueFixtureUser("audr", "user", "normal");
        var revalidatedBrowser = system.newBrowser();
        assertThat(system.login(revalidatedBrowser, system.csrf(revalidatedBrowser), revalidated).response
                .statusCode()).isEqualTo(200);
        system.setStatus(revalidated.account(), "disabled");
        assertThat(system.getNoWait(revalidatedBrowser, "/api/v1/users/me").statusCode()).isEqualTo(401);

        assertThat(system.auditCount("LOGIN", "SUCCESS", ordinary.account())).isPositive();
        assertThat(system.auditCount("ADMIN_ACCESS", "DENIED", ordinary.account())).isPositive();
        assertThat(system.auditCount("LOGIN", "REJECTED", ordinary.account())).isPositive();
        assertThat(system.auditCount("LOGIN", "REJECTED", disabled.account())).isPositive();
        assertThat(system.auditCount("IDENTITY_CHECK", "REJECTED", revalidated.account())).isPositive();

        String dump = system.auditDump();
        assertThat(dump)
                .as("audit rows contain no password, hash, session id or service credential")
                .doesNotContain(system.administrator.password(), ordinary.password(), disabled.password(),
                        revalidated.password(), system.passwordHash(ordinary.account()),
                        ordinarySession, system.internalCredential);
    }

    @Test
    void sourceAddressFailuresBlockEveryAccountFromThatSourceWithoutRevealingAccountExistence()
            throws Exception {
        String source = "127.30.1.1";
        var browser = system.newBrowserAt(source);
        var token = system.csrf(browser);
        for (int index = 0; index < 10; index++) {
            assertCredentialRejection(system.loginRaw(browser, token, unknownAccount("shared"), Map.of()));
        }

        var unknown = system.loginRaw(browser, token, unknownAccount("blocked"), Map.of());
        var existing = system.loginRaw(browser, token, new AuthenticationSystem.FixtureUser(
                system.ordinaryUser.account(), "wrong-" + UUID.randomUUID(), "user", "normal"), Map.of());
        assertRateLimited(unknown);
        assertRateLimited(existing);
        assertThat(JSON.readTree(unknown.body()).path("message").asText())
                .as("429 must not reveal whether the account exists")
                .isEqualTo(JSON.readTree(existing.body()).path("message").asText());

        assertThat(system.csrf(system.newBrowserAt(source)).response.statusCode())
                .as("only login is limited; the CSRF endpoint still serves a blocked source").isEqualTo(200);
        assertThat(system.getNoWait(system.newBrowserAt(source), "/api/v1/users/me").statusCode())
                .as("an anonymous protected read is still an authentication rejection, not a rate limit")
                .isEqualTo(401);

        var keys = system.redisKeys(system.loginRateLimitNamespace() + ":*");
        assertThat(keys)
                .anyMatch(key -> key.endsWith(":source:" + source + ":failures"))
                .anyMatch(key -> key.endsWith(":source:" + source + ":blocked"));
        for (String key : keys) {
            assertThat(key).as("rate-limit keys carry no credential material")
                    .doesNotContain("password", "secret", system.internalCredential);
        }
    }

    @Test
    void accountLimitSpansSourcesAndUsesTheAuthenticationNormalization() throws Exception {
        var target = system.uniqueFixtureUser("acct", "user", "normal");
        String wrong = "wrong-" + UUID.randomUUID();
        for (int index = 1; index <= 10; index++) {
            var browser = system.newBrowserAt("127.31.1." + index);
            var token = system.csrf(browser);
            String variant = switch (index % 3) {
                case 0 -> " " + target.account().toUpperCase(Locale.ROOT) + " ";
                case 1 -> target.account().substring(0, 1).toUpperCase(Locale.ROOT)
                        + target.account().substring(1);
                default -> target.account();
            };
            assertCredentialRejection(system.loginRaw(browser, token,
                    new AuthenticationSystem.FixtureUser(variant, wrong, "user", "normal"), Map.of()));
        }

        var blockedBrowser = system.newBrowserAt("127.31.2.1");
        assertRateLimited(system.loginRaw(blockedBrowser, system.csrf(blockedBrowser),
                new AuthenticationSystem.FixtureUser(
                        "  " + target.account().toUpperCase(Locale.ROOT) + "  ", wrong, "user", "normal"),
                Map.of()));

        var otherBrowser = system.newBrowserAt("127.31.1.1");
        assertCredentialRejection(system.loginRaw(otherBrowser, system.csrf(otherBrowser),
                unknownAccount("other"), Map.of()));
    }

    @Test
    void concurrentFailuresAdmitExactlyTheThreshold() throws Exception {
        String source = "127.32.1.1";
        int count = 20;
        var browsers = new ArrayList<AuthenticationSystem.Browser>();
        var tokens = new ArrayList<AuthenticationSystem.CsrfToken>();
        for (int index = 0; index < count; index++) {
            var browser = system.newBrowserAt(source);
            browsers.add(browser);
            tokens.add(system.csrf(browser));
        }
        var credentials = unknownAccount("race");
        var start = new java.util.concurrent.CountDownLatch(1);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(count);
        try {
            var futures = new ArrayList<java.util.concurrent.Future<HttpResponse<String>>>();
            for (int index = 0; index < count; index++) {
                int position = index;
                futures.add(executor.submit(() -> {
                    start.await();
                    return system.loginRaw(browsers.get(position), tokens.get(position), credentials, Map.of());
                }));
            }
            start.countDown();
            var responses = new ArrayList<HttpResponse<String>>();
            for (var future : futures) {
                responses.add(future.get(30, TimeUnit.SECONDS));
            }
            assertThat(responses).allSatisfy(response ->
                    assertThat(response.statusCode()).as(response.body()).isIn(401, 429));
            assertThat(responses).filteredOn(response -> response.statusCode() == 401).hasSize(10);
            assertThat(responses).filteredOn(response -> response.statusCode() == 429).hasSize(10);
            responses.stream().filter(response -> response.statusCode() == 429)
                    .forEach(this::assertRateLimited);
        } finally {
            executor.shutdownNow();
        }

        var afterwards = system.newBrowserAt(source);
        assertRateLimited(system.loginRaw(afterwards, system.csrf(afterwards),
                unknownAccount("after"), Map.of()));
    }

    @Test
    void forgedForwardingAndInternalHeadersCannotChooseTheCountingSource() throws Exception {
        String actualSource = "127.33.1.1";
        var browser = system.newBrowserAt(actualSource);
        var token = system.csrf(browser);
        for (int index = 0; index < 10; index++) {
            assertCredentialRejection(system.loginRaw(browser, token, unknownAccount("forge"),
                    forgedHeaders(index)));
        }
        assertRateLimited(system.loginRaw(browser, token, unknownAccount("forge"), forgedHeaders(20)));

        var otherSource = system.newBrowserAt("127.33.1.2");
        assertCredentialRejection(system.loginRaw(otherSource, system.csrf(otherSource),
                unknownAccount("forge"), forgedHeaders(0)));

        var sourceKeys = system.redisKeys(system.loginRateLimitNamespace() + ":source:*");
        assertThat(sourceKeys)
                .anyMatch(key -> key.endsWith(":source:" + actualSource + ":blocked"))
                .noneMatch(key -> key.contains("198.51.") || key.contains("203.0.113.")
                        || key.contains("192.0.2.") || key.contains("198.18."));
    }

    @Test
    void aSuccessfulLoginDoesNotResetTheSourceFailureWindow() throws Exception {
        String source = "127.35.1.1";
        var successful = system.uniqueFixtureUser("suc", "user", "normal");
        var failing = system.newBrowserAt(source);
        var failingToken = system.csrf(failing);
        assertCredentialRejection(system.loginRaw(failing, failingToken, unknownAccount("keep"), Map.of()));

        var successBrowser = system.newBrowserAt(source);
        var success = system.loginRaw(successBrowser, system.csrf(successBrowser), successful, Map.of());
        assertThat(success.statusCode()).as(success.body()).isEqualTo(200);

        for (int index = 0; index < 9; index++) {
            assertCredentialRejection(system.loginRaw(failing, failingToken, unknownAccount("keep"),
                    Map.of()));
        }
        assertRateLimited(system.loginRaw(failing, failingToken, unknownAccount("keep"), Map.of()));
    }

    @Test
    void aBlockExpiresOnItsOwnAndRepeatedRejectionsDoNotExtendIt() throws Exception {
        String source = "127.36.1.1";
        var eventual = system.uniqueFixtureUser("exp", "user", "normal");
        var browser = system.newBrowserAt(source);
        var token = system.csrf(browser);
        for (int index = 0; index < 10; index++) {
            assertCredentialRejection(system.loginRaw(browser, token, unknownAccount("expire"), Map.of()));
        }
        String blockKey = system.loginRateLimitNamespace() + ":source:" + source + ":blocked";
        long armed = system.redisPttl(blockKey);
        assertThat(armed).as("the 10th failure must arm the test block")
                .isBetween(1L, 30_000L);
        var keys = system.redisKeys(system.loginRateLimitNamespace() + ":source:" + source + ":*");
        assertThat(keys).anyMatch(key -> key.endsWith(":failures"))
                .anyMatch(key -> key.endsWith(":blocked"));
        for (String key : keys) {
            assertThat(key).doesNotContain(system.administrator.password(), eventual.password(),
                    system.internalCredential);
        }

        for (int index = 0; index < 3; index++) {
            assertRateLimited(system.loginRaw(browser, token, unknownAccount("expire"), Map.of()));
        }
        long afterRejections = system.redisPttl(blockKey);
        assertThat(afterRejections).as("rejected logins must not extend their own block")
                .isPositive().isLessThan(armed);

        // Time is controllable in tests: shortening the keys is the equivalent of waiting out the
        // configured block without making the suite sleep for tens of seconds.
        for (String key : keys) {
            system.expireSoon(key);
        }

        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (system.redisPttl(blockKey) != -2 && System.nanoTime() < deadline) {
            Thread.sleep(100);
        }
        assertThat(system.redisPttl(blockKey)).as("the block expires without further failures")
                .isEqualTo(-2);

        var fresh = system.newBrowserAt(source);
        var login = system.loginRaw(fresh, system.csrf(fresh), eventual, Map.of());
        assertThat(login.statusCode()).as("the correct login works after the block expires: %s",
                login.body()).isEqualTo(200);
    }

    @Test
    void aDirectUntrustedClientCannotChooseItsCountingSource() throws Exception {
        String source = "127.34.1.1";
        var browser = system.newBrowserAt(source);
        var token = system.csrfDirect(browser);
        for (int index = 0; index < 10; index++) {
            assertCredentialRejection(system.directLoginRaw(browser, token, unknownAccount("direct"),
                    Map.of("X-Internal-Client-Address", "198.18.1." + (10 + index),
                            "Forwarded", "for=198.51.100." + (10 + index),
                            "X-Forwarded-For", "203.0.113." + (10 + index))));
        }
        assertRateLimited(system.directLoginRaw(browser, token, unknownAccount("direct"),
                Map.of("X-Internal-Client-Address", "198.18.1.99")));
        assertThat(system.redisKeys(system.loginRateLimitNamespace() + ":source:*"))
                .anyMatch(key -> key.endsWith(":source:" + source + ":blocked"))
                .noneMatch(key -> key.contains("198.18.") || key.contains("198.51.")
                        || key.contains("203.0.113."));
    }

    private AuthenticationSystem.FixtureUser unknownAccount(String prefix) {
        return new AuthenticationSystem.FixtureUser(
                prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8),
                "wrong-" + UUID.randomUUID(), "user", "normal");
    }

    private Map<String, String> forgedHeaders(int index) {
        return Map.of(
                "Forwarded", "for=198.51.100." + (10 + index),
                "X-Forwarded-For", "203.0.113." + (10 + index),
                "X-Real-IP", "192.0.2." + (10 + index),
                "X-Internal-Client-Address", "198.18.0." + (10 + index));
    }

    private void assertCredentialRejection(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(401);
        assertThat(JSON.readTree(response.body()).path("code").asInt(-1)).isEqualTo(40101);
    }

    private void assertRateLimited(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(429);
        var body = JSON.readTree(response.body());
        assertThat(body.path("code").asInt(-1)).isEqualTo(42900);
        assertThat(body.path("data").size()).as("429 data exposes only the retry delay").isEqualTo(1);
        long header = Long.parseLong(response.headers().firstValue("Retry-After").orElseThrow());
        long data = body.path("data").path("retryAfterSeconds").asLong();
        assertThat(header).as("Retry-After and data.retryAfterSeconds must agree").isEqualTo(data);
        assertThat(data).isPositive();
    }

    private void assertLoginError(HttpResponse<String> response, int status, int code,
                                  AuthenticationSystem.Browser browser) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        var body = JSON.readTree(response.body());
        assertThat(body.path("code").asInt(-1)).isEqualTo(code);
        assertThat(body.path("data").isNull()).isTrue();
        assertThat(browser.hasCookie("BJSESSION")).isTrue();
    }

    private void assertBasicContract(HttpResponse<String> response, String path) {
        assertThat(response.headers().allValues("Cache-Control").stream()
                .flatMap(value -> Arrays.stream(value.toLowerCase(Locale.ROOT).split(",")))
                .map(String::strip).toList()).contains("no-store");
        assertThat(response.headers().firstValue("X-Request-ID")).as(path).isPresent();
    }

    private void assertSessionCookie(HttpResponse<String> response,
                                     AuthenticationSystem.Browser browser) {
        var sessionCookies = response.headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("BJSESSION=")).toList();
        assertThat(sessionCookies).hasSize(1);
        String sessionCookie = sessionCookies.getFirst();
        assertThat(sessionCookie.substring("BJSESSION=".length()).split(";", 2)[0]).isNotBlank();
        var attributes = Arrays.stream(sessionCookie.toLowerCase(Locale.ROOT).split(";"))
                .map(String::strip).toList();
        assertThat(attributes).contains("httponly", "path=/", "samesite=lax").doesNotContain("secure");
        assertThat(browser.cookie("BJSESSION")).isNotBlank();
    }

    private String sessionCookieValue(AuthenticationSystem.Browser browser) {
        return browser.cookie("BJSESSION");
    }

    /** Actual service processes and disposable infrastructure, reusable by later HTTP flow slices. */
    static final class AuthenticationSystem implements AutoCloseable {
        private final String runId = UUID.randomUUID().toString().replace("-", "");
        private final Map<String, String> extraEnvironment;
        private final int userInstances;
        private final boolean problemEnabled;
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
        private final String internalCredential = "internal-"
                + UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "");
        private final java.util.concurrent.atomic.AtomicInteger fixtureCounter =
                new java.util.concurrent.atomic.AtomicInteger();
        private int gatewayPort;
        private int userPort;
        private int userHealthPort;
        private int secondUserPort;
        private int problemPort;
        private int problemHealthPort;
        private RunningApplication user;
        private RunningApplication secondUser;
        private RunningApplication problem;
        private String userClasspath;
        private String gatewayClasspath;
        private String problemDatabaseName;
        private String problemDatabasePassword;
        private MySQLContainer database;
        private GenericContainer<?> nacos;
        private GenericContainer<?> redis;
        private String redisPassword;
        private LettuceConnectionFactory redisConnectionFactory;
        private StringRedisTemplate redisTemplate;
        private org.springframework.data.redis.core.RedisTemplate<String, Object> sessionRedisTemplate;
        private Map<String, String> userEnvironment = Map.of();

        AuthenticationSystem() {
            this(Map.of(), 1, false);
        }

        AuthenticationSystem(Map<String, String> extraEnvironment) {
            this(extraEnvironment, 1, false);
        }

        AuthenticationSystem(Map<String, String> extraEnvironment, int userInstances) {
            this(extraEnvironment, userInstances, false);
        }

        AuthenticationSystem(Map<String, String> extraEnvironment, int userInstances, boolean problemEnabled) {
            this.extraEnvironment = Map.copyOf(extraEnvironment);
            this.userInstances = userInstances;
            this.problemEnabled = problemEnabled;
        }

        void start() throws Exception {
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
            if (problemEnabled) {
                startProblem();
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
        private void startProblem() throws Exception {
            Path jar = backend.resolve("byte-judge-models/byte-judge-problem-model/target/"
                    + "byte-judge-problem-model-0.0.1-SNAPSHOT.jar");
            assertThat(jar).as("Build the problem executable JAR first: "
                    + "./mvnw.cmd -pl byte-judge-models/byte-judge-problem-model -am package -DskipTests")
                    .isRegularFile();
            createProblemDatabase();
            Files.createDirectories(artifactRoot());
            try (var port = reservePort(); var managementPort = reservePort()) {
                problemPort = port.getLocalPort();
                problemHealthPort = managementPort.getLocalPort();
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
                overrides.put("MANAGEMENT_PORT", Integer.toString(problemHealthPort));
                problem = launchJar("problem", jar,
                        webEnvironment(overrides, "problem", problemPort, problemHealthPort));
                awaitHealth(problem, problemHealthPort, true);
                awaitDiscovery(nacos, "byte-judge-problem-model", problemPort);
                System.out.println("PROBLEM_HTTP_READY port=" + problemPort
                        + " log=" + logs.resolve("problem.console.log"));
            }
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

        int problemPort() {
            return problemPort;
        }

        String problemCredential() {
            return environment.get("BYTE_JUDGE_INTERNAL_PROBLEM_CREDENTIAL");
        }

        Path problemConsoleLog() {
            return logs.resolve("problem.console.log");
        }

        Path problemApplicationLog() {
            return logs.resolve("problem/application.log");
        }

        void awaitProblemApplicationLog(String expected) throws Exception {
            awaitApplicationLog(problemApplicationLog(), expected, Duration.ofSeconds(20));
        }

        URI problemUri(String path) {
            return URI.create("http://127.0.0.1:" + problemPort + path);
        }

        /** Gateway call whose upstream is the problem service, waited on through its access log. */
        HttpResponse<String> problemCall(Browser browser, String method, String path,
                                         Map<String, String> headers, byte[] body,
                                         String contentType) throws Exception {
            String probed = probe(path);
            var builder = HttpRequest.newBuilder(gatewayUri(probed)).timeout(Duration.ofSeconds(20))
                    .method(method, body == null
                            ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofByteArray(body));
            if (contentType != null) {
                builder.header("Content-Type", contentType);
            }
            headers.forEach(builder::header);
            var response = browser.perform(builder);
            awaitProblemAccess(method, probed, response);
            return response;
        }

        /** Authenticated admin call expected to be refused at the gateway before proxying. */
        HttpResponse<String> problemCallNoWait(Browser browser, String method, String path,
                                               Map<String, String> headers, byte[] body,
                                               String contentType) throws Exception {
            var builder = HttpRequest.newBuilder(gatewayUri(probe(path))).timeout(Duration.ofSeconds(20))
                    .method(method, body == null
                            ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofByteArray(body));
            if (contentType != null) {
                builder.header("Content-Type", contentType);
            }
            headers.forEach(builder::header);
            return browser.perform(builder);
        }

        /** Direct problem-service call, bypassing the gateway on purpose. */
        HttpResponse<String> problemDirectCall(Browser browser, String method, String path,
                                               Map<String, String> headers, byte[] body,
                                               String contentType) throws Exception {
            var builder = HttpRequest.newBuilder(problemUri(probe(path))).timeout(Duration.ofSeconds(20))
                    .method(method, body == null
                            ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofByteArray(body));
            if (contentType != null) {
                builder.header("Content-Type", contentType);
            }
            headers.forEach(builder::header);
            return browser.perform(builder);
        }

        void awaitProblemAccess(String method, String path, HttpResponse<String> response) throws Exception {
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

        Connection connectProblem() throws Exception {
            return java.sql.DriverManager.getConnection(problemJdbcUrl(),
                    problemDatabaseName, problemDatabasePassword);
        }

        long problemAuditCount(String event, String outcome, long problemId) throws Exception {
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

        String problemAuditDump() throws Exception {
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

        record CsrfToken(HttpResponse<String> response, String headerName, String token) { }

        CsrfToken csrf(Browser browser) throws Exception {
            String path = probe("/api/v1/auth/csrf");
            var response = browser.perform(HttpRequest.newBuilder(gatewayUri(path))
                    .timeout(Duration.ofSeconds(10)).GET());
            awaitUserAccess("GET", path, response);
            var body = JSON.readTree(response.body());
            return new CsrfToken(response, body.path("data").path("headerName").asText(),
                    body.path("data").path("token").asText());
        }

        record LoginResult(HttpResponse<String> response) { }

        LoginResult login(Browser browser, CsrfToken token, Credentials credentials) throws Exception {
            return login(browser, token, credentials, "");
        }

        LoginResult login(Browser browser, CsrfToken token, Credentials credentials, String extraJson)
                throws Exception {
            return new LoginResult(post(browser, "/api/v1/auth/login", "application/json",
                    token.headerName(), token.token(), loginBody(credentials, extraJson)));
        }

        private String loginBody(Credentials credentials) throws Exception {
            return loginBody(credentials, "");
        }

        private String loginBody(Credentials credentials, String extraJson) throws Exception {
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

        private Connection connect() throws Exception {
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

    @FunctionalInterface
    private interface CheckedCondition {
        boolean test() throws Exception;
    }
}
