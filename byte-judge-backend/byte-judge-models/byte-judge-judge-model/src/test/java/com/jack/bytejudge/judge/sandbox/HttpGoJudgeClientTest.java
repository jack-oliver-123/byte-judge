package com.jack.bytejudge.judge.sandbox;

import com.jack.bytejudge.judge.sandbox.protocol.Cmd;
import com.jack.bytejudge.judge.sandbox.protocol.CmdFile;
import com.jack.bytejudge.judge.sandbox.protocol.FileError;
import com.jack.bytejudge.judge.sandbox.protocol.GoJudgeVersion;
import com.jack.bytejudge.judge.sandbox.protocol.RunResult;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Exercises the sandbox client against a local JDK {@link HttpServer} stub. No Docker container and
 * no real go-judge is involved: the stub replays the response shapes recorded by
 * {@code byte-judge-backend/prototype/java21-judge/run-prototype.mjs} and captures the request the
 * client actually sent.
 */
class HttpGoJudgeClientTest {

    private static final String SANDBOX_ENV = "PATH=/usr/lib/jvm/bin:/usr/bin:/bin";
    private static final long ONE_MIB = 1024L * 1024L;

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private HttpServer stub;
    private HttpGoJudgeClient client;

    private String requestedMethod;
    private String requestedPath;
    private String requestedContentType;
    private byte[] requestedBody;
    private int requestCount;

    private int replyStatus;
    private byte[] replyBody;

    @BeforeEach
    void startStubSandbox() throws IOException {
        stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext("/", this::handle);
        stub.start();
        replyStatus = 200;
        replyBody = new byte[0];
        client = new HttpGoJudgeClient(baseUrlOf(stub), Duration.ofSeconds(2), Duration.ofSeconds(5));
    }

    @AfterEach
    void stopStubSandbox() {
        stub.stop(0);
    }

    @Test
    void versionReadsTheBuildIdentityAndTheAdvertisedCapabilities() {
        replyBody = utf8("""
                {"version":"1.14.2","buildVersion":"c8a9f4b","goVersion":"go1.27.4",
                 "platform":"linux/amd64","builtAt":"2025-10-21T07:10:00Z",
                 "capabilities":{"procPeak":true,"symlink":true,"stream":true,"copyOutOptional":false}}
                """);

        GoJudgeVersion version = client.version();

        assertThat(requestedMethod).isEqualTo("GET");
        assertThat(requestedPath).isEqualTo("/version");
        assertThat(requestedBody).isEmpty();
        assertThat(version.version()).isEqualTo("1.14.2");
        assertThat(version.goVersion()).isEqualTo("go1.27.4");
        assertThat(version.platform()).isEqualTo("linux/amd64");
        assertThat(version.capabilities())
                .containsEntry("procPeak", true)
                .containsEntry("stream", true)
                .containsEntry("copyOutOptional", false);
    }

    @Test
    void runSendsThePrototypeRequestShapeAndReadsTheResult() throws IOException {
        replyBody = utf8("""
                [{"status":"Accepted","exitStatus":0,"time":92000000,"runTime":361000000,
                  "memory":50331648,"procPeak":13,
                  "files":{"stdout":"3\\n","stderr":""},
                  "fileIds":{"stdout":"stdout-fid"}}]
                """);

        List<RunResult> results = client.run(List.of(compileCommand()));

        assertThat(requestedMethod).isEqualTo("POST");
        assertThat(requestedPath).isEqualTo("/run");
        assertThat(requestedContentType).isEqualTo("application/json");

        JsonNode request = objectMapper.readTree(requestedBody);
        assertThat(request.get("requestId").asString()).isNotBlank();
        assertThat(request.get("cmd").size()).isEqualTo(1);
        JsonNode command = request.get("cmd").get(0);
        assertThat(command.get("args").size()).isEqualTo(6);
        assertThat(command.get("args").get(0).asString()).isEqualTo("/usr/lib/jvm/bin/javac");
        assertThat(command.get("args").get(5).asString()).isEqualTo("Main.java");
        assertThat(command.get("env").get(0).asString()).isEqualTo(SANDBOX_ENV);
        assertThat(command.get("files").size()).isEqualTo(2);
        assertThat(command.get("files").get(0).get("src").asString()).isEqualTo("/dev/null");
        assertThat(command.get("files").get(0).has("content")).isFalse();
        assertThat(command.get("files").get(1).get("name").asString()).isEqualTo("stdout");
        assertThat(command.get("files").get(1).get("max").asLong()).isEqualTo(ONE_MIB);
        assertThat(command.get("cpuLimit").asLong()).isEqualTo(30_000_000_000L);
        assertThat(command.get("clockLimit").asLong()).isEqualTo(30_000_000_000L);
        assertThat(command.get("memoryLimit").asLong()).isEqualTo(1024L * ONE_MIB);
        assertThat(command.get("procLimit").asLong()).isEqualTo(128L);
        assertThat(command.get("copyIn").get("Main.java").get("content").asString())
                .isEqualTo("class Main { }");
        assertThat(command.get("copyOutCached").get(0).asString()).isEqualTo("Main.class");

        assertThat(results).hasSize(1);
        RunResult result = results.get(0);
        assertThat(result.status()).isEqualTo("Accepted");
        assertThat(result.exitStatus()).isZero();
        assertThat(result.time()).isEqualTo(92_000_000L);
        assertThat(result.runTime()).isEqualTo(361_000_000L);
        assertThat(result.memory()).isEqualTo(50_331_648L);
        assertThat(result.procPeak()).isEqualTo(13L);
        assertThat(result.files()).containsEntry("stdout", "3\n").containsEntry("stderr", "");
        assertThat(result.fileIds()).containsEntry("stdout", "stdout-fid");
    }

    @Test
    void runSendsEmptyStdinAndACachedFileReferenceForTheSecondCommand() throws IOException {
        replyBody = utf8("[{\"status\":\"Accepted\",\"exitStatus\":0},{\"status\":\"Accepted\",\"exitStatus\":0}]");

        client.run(List.of(compileCommand(), runCommand()));

        JsonNode commands = objectMapper.readTree(requestedBody).get("cmd");
        assertThat(commands.size()).isEqualTo(2);
        JsonNode run = commands.get(1);
        assertThat(run.get("args").get(0).asString()).isEqualTo("/usr/lib/jvm/bin/java");
        assertThat(run.get("files").get(0).get("content").asString()).isEmpty();
        assertThat(run.get("files").get(0).has("name")).isFalse();
        assertThat(run.get("copyIn").get("Main.class").get("fileId").asString())
                .isEqualTo("class-fid");
        assertThat(run.get("copyIn").get("Main.class").has("content")).isFalse();
        assertThat(run.get("copyOutCached").get(1).asString()).isEqualTo("stderr");
        assertThat(run.get("cpuLimit").asLong()).isEqualTo(2_000_000_000L);
        assertThat(run.get("clockLimit").asLong()).isEqualTo(5_000_000_000L);
        assertThat(run.get("memoryLimit").asLong()).isEqualTo(512L * ONE_MIB);
    }

    @Test
    void runExposesRawFailureEvidenceWithoutClassifyingIt() {
        replyBody = utf8("""
                [{"status":"Output Limit Exceeded","exitStatus":0,"time":133000000,"runTime":520000000,
                  "memory":53267660,"procPeak":13,"files":{"stdout":null},"fileIds":{},
                  "fileError":[{"name":"stdout","type":"CollectSizeExceeded",
                                "message":"collect size exceeded"}]}]
                """);

        RunResult result = client.run(List.of(runCommand())).get(0);

        assertThat(result.status()).isEqualTo("Output Limit Exceeded");
        assertThat(result.files()).containsEntry("stdout", null);
        assertThat(result.fileError()).extracting(FileError::type)
                .containsExactly("CollectSizeExceeded");
        assertThat(result.fileError()).extracting(FileError::name).containsExactly("stdout");
    }

    @Test
    void fetchFileReturnsTheExactBytesOfTheCachedFile() {
        byte[] stdout = new byte[] {'3', '\n', (byte) 0xff, 0x00, (byte) 0xc3};
        replyBody = stdout;

        byte[] fetched = client.fetchFile("6f1c0a2d");

        assertThat(requestedMethod).isEqualTo("GET");
        assertThat(requestedPath).isEqualTo("/file/6f1c0a2d");
        assertThat(requestedBody).isEmpty();
        assertThat(fetched).isEqualTo(stdout);
    }

    @Test
    void deleteFileUsesTheDeleteMethodOnTheSameEndpoint() {
        client.deleteFile("6f1c0a2d");

        assertThat(requestCount).isEqualTo(1);
        assertThat(requestedMethod).isEqualTo("DELETE");
        assertThat(requestedPath).isEqualTo("/file/6f1c0a2d");
    }

    @Test
    void aRejectedRunRaisesSandboxExceptionWithStageStatusAndRawBody() {
        replyStatus = 500;
        replyBody = utf8("{\"error\":\"cgroup: failed to set memory swap limit\"}");

        SandboxException failure = catchThrowableOfType(() -> client.run(List.of(runCommand())),
                SandboxException.class);

        assertThat(failure).isNotNull();
        assertThat(failure.stage()).isEqualTo(SandboxException.Stage.RUN);
        assertThat(failure.httpStatus()).isEqualTo(500);
        assertThat(failure.hasHttpStatus()).isTrue();
        assertThat(failure.detail()).isEqualTo("the sandbox rejected the request");
        assertThat(failure.rawSnippet()).contains("cgroup: failed to set memory swap limit");
        assertThat(failure).hasMessageContaining("RUN")
                .hasMessageContaining("HTTP 500")
                .hasMessageContaining("cgroup");
    }

    @Test
    void anUndecodableVersionBodyRaisesSandboxExceptionWithTheRawExcerpt() {
        replyBody = utf8("<html>not json</html>");

        SandboxException failure = catchThrowableOfType(client::version, SandboxException.class);

        assertThat(failure).isNotNull();
        assertThat(failure.stage()).isEqualTo(SandboxException.Stage.VERSION);
        assertThat(failure.httpStatus()).isEqualTo(200);
        assertThat(failure.detail()).isEqualTo("the response body could not be decoded");
        assertThat(failure.rawSnippet()).contains("not json");
        assertThat(failure).hasCauseInstanceOf(JacksonException.class);
    }

    @Test
    void aResultCountThatDoesNotMatchTheCommandsRaisesSandboxException() {
        replyBody = utf8("[]");

        SandboxException failure = catchThrowableOfType(() -> client.run(List.of(runCommand())),
                SandboxException.class);

        assertThat(failure).isNotNull();
        assertThat(failure.stage()).isEqualTo(SandboxException.Stage.RUN);
        assertThat(failure.httpStatus()).isEqualTo(200);
        assertThat(failure).hasMessageContaining("expected 1 result(s)")
                .hasMessageContaining("received 0");
    }

    @Test
    void aRejectedFileReadRaisesSandboxExceptionWithTheFetchStage() {
        replyStatus = 404;
        replyBody = utf8("file not found");

        SandboxException failure = catchThrowableOfType(() -> client.fetchFile("6f1c0a2d"),
                SandboxException.class);

        assertThat(failure).isNotNull();
        assertThat(failure.stage()).isEqualTo(SandboxException.Stage.FETCH_FILE);
        assertThat(failure.httpStatus()).isEqualTo(404);
        assertThat(failure.detail()).isEqualTo("the sandbox rejected the file read");
        assertThat(failure.rawSnippet()).isEqualTo("file not found");
    }

    @Test
    void aRejectedFileDeleteRaisesSandboxExceptionWithTheDeleteStage() {
        replyStatus = 500;
        replyBody = utf8("boom");

        SandboxException failure = catchThrowableOfType(() -> client.deleteFile("6f1c0a2d"),
                SandboxException.class);

        assertThat(failure).isNotNull();
        assertThat(failure.stage()).isEqualTo(SandboxException.Stage.DELETE_FILE);
        assertThat(failure.httpStatus()).isEqualTo(500);
        assertThat(failure.detail()).isEqualTo("the sandbox rejected the file delete");
    }

    @Test
    void anUnreachableSandboxRaisesSandboxExceptionWithoutAnHttpStatus() throws IOException {
        int closedPort;
        try (ServerSocket probe = new ServerSocket(0)) {
            closedPort = probe.getLocalPort();
        }
        HttpGoJudgeClient unreachable = new HttpGoJudgeClient(
                URI.create("http://127.0.0.1:" + closedPort), Duration.ofSeconds(1), Duration.ofSeconds(1));

        SandboxException failure = catchThrowableOfType(unreachable::version, SandboxException.class);

        assertThat(failure).isNotNull();
        assertThat(failure.stage()).isEqualTo(SandboxException.Stage.VERSION);
        assertThat(failure.httpStatus()).isEqualTo(SandboxException.NO_HTTP_STATUS);
        assertThat(failure.hasHttpStatus()).isFalse();
        assertThat(failure.detail()).isEqualTo("the sandbox is unreachable");
        assertThat(failure).hasMessageContaining("no HTTP response");
    }

    @Test
    void aBlankFileIdentifierIsRejectedBeforeAnyRequestIsSent() {
        assertThatThrownBy(() -> client.fetchFile(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.deleteFile(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(requestCount).isZero();
    }

    @Test
    void runRejectsAnEmptyCommandListWithoutCallingTheSandbox() {
        assertThatThrownBy(() -> client.run(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(requestCount).isZero();
    }

    private Cmd compileCommand() {
        return new Cmd(
                List.of("/usr/lib/jvm/bin/javac", "-encoding", "UTF-8", "-d", "/w", "Main.java"),
                List.of(SANDBOX_ENV),
                List.of(
                        new CmdFile("/dev/null", null, null, null, null),
                        new CmdFile(null, null, "stdout", ONE_MIB, null)),
                30_000_000_000L,
                1024L * ONE_MIB,
                30_000_000_000L,
                128L,
                Map.of("Main.java", new CmdFile(null, "class Main { }", null, null, null)),
                List.of("Main.class"));
    }

    private Cmd runCommand() {
        return new Cmd(
                List.of("/usr/lib/jvm/bin/java", "-Xmx384m", "-XX:+UseSerialGC", "Main"),
                List.of(SANDBOX_ENV),
                List.of(
                        new CmdFile(null, "", null, null, null),
                        new CmdFile(null, null, "stdout", ONE_MIB, null)),
                2_000_000_000L,
                512L * ONE_MIB,
                5_000_000_000L,
                128L,
                Map.of("Main.class", new CmdFile(null, null, null, null, "class-fid")),
                List.of("stdout", "stderr"));
    }

    private void handle(HttpExchange exchange) throws IOException {
        requestCount++;
        requestedMethod = exchange.getRequestMethod();
        requestedPath = exchange.getRequestURI().getPath();
        requestedContentType = exchange.getRequestHeaders().getFirst("Content-Type");
        requestedBody = exchange.getRequestBody().readAllBytes();
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        if (replyBody.length == 0) {
            exchange.sendResponseHeaders(replyStatus, -1);
        } else {
            exchange.sendResponseHeaders(replyStatus, replyBody.length);
            try (OutputStream responseBody = exchange.getResponseBody()) {
                responseBody.write(replyBody);
            }
        }
        exchange.close();
    }

    private static URI baseUrlOf(HttpServer server) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
