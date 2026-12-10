package com.jack.bytejudge.judge.execution.application;

import com.jack.bytejudge.judge.execution.domain.ExecutionOutcome;
import com.jack.bytejudge.judge.execution.domain.ExecutionPoint;
import com.jack.bytejudge.judge.execution.domain.ExecutionRequest;
import com.jack.bytejudge.judge.execution.domain.ExecutionVerdict;
import com.jack.bytejudge.judge.execution.domain.JudgeEnvironment;
import com.jack.bytejudge.judge.execution.domain.ResourceLimits;
import com.jack.bytejudge.judge.execution.domain.UnknownEnvironmentException;
import com.jack.bytejudge.judge.execution.domain.VerdictClassifier;
import com.jack.bytejudge.judge.sandbox.HttpGoJudgeClient;
import com.jack.bytejudge.judge.sandbox.SandboxException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Drives the whole judge-side execution against a local JDK {@link HttpServer} that speaks the
 * go-judge protocol the prototype recorded. No container is involved: the stub replays the response
 * shapes and the test asserts the commands the service actually sent.
 */
class ValidationExecutionServiceTest {

    private static final JudgeEnvironment ENVIRONMENT = new JudgeEnvironment("java21-test",
            "/usr/lib/jvm/bin/javac", "/usr/lib/jvm/bin/java", "Main.java", "Main",
            List.of("-XX:+UseSerialGC"), 75);
    private static final ResourceLimits LIMITS = new ResourceLimits(2_000, 5_000, 512);

    private final JsonMapper json = JsonMapper.builder().build();
    private final List<JsonNode> runRequests = new ArrayList<>();
    private final Deque<String> runReplies = new ArrayDeque<>();
    private final Map<String, byte[]> cachedFiles = new HashMap<>();
    private final List<String> deletedFiles = new ArrayList<>();

    private HttpServer stub;
    private ValidationExecutionService service;

    @BeforeEach
    void startStubSandbox() throws IOException {
        stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext("/", this::handle);
        stub.start();
        URI baseUrl = URI.create("http://127.0.0.1:" + stub.getAddress().getPort());
        HttpGoJudgeClient client = new HttpGoJudgeClient(baseUrl, Duration.ofSeconds(2),
                Duration.ofSeconds(5));
        service = new ValidationExecutionService(client, client,
                new ExecutionEnvironmentRegistry(List.of(ENVIRONMENT)), new VerdictClassifier());
    }

    @AfterEach
    void stopStubSandbox() {
        stub.stop(0);
    }

    @Test
    void compilesOnceThenRunsEachPointAndReportsBothRowsOfAPoint() {
        replyCompiled();
        replyRun("Accepted", 0, "out-1");
        replyRun("Accepted", 0, "out-2");
        cachedFiles.put("out-1", utf8("3\n"));
        cachedFiles.put("out-2", utf8("300000000000\n"));

        ExecutionOutcome outcome = service.execute(request(twoPassingPoints()));

        assertThat(outcome.status()).isEqualTo(ExecutionOutcome.PASSED);
        assertThat(outcome.executionFailureReason()).isNull();
        assertThat(outcome.compile().status()).isEqualTo("Accepted");
        assertThat(outcome.cases()).extracting(c -> c.caseNo()).containsExactly(3, 4, 1, 2);
        assertThat(outcome.cases()).allSatisfy(c ->
                assertThat(c.verdict()).isEqualTo(ExecutionVerdict.AC));
        assertThat(runRequests).hasSize(3);

        JsonNode compile = runRequests.get(0).get("cmd").get(0);
        assertThat(compile.get("args").get(0).asString()).isEqualTo("/usr/lib/jvm/bin/javac");
        assertThat(compile.get("copyIn").get("Main.java").get("content").asString())
                .contains("class Main");
        assertThat(compile.get("copyOutCached").get(0).asString()).isEqualTo("Main.class");
        assertThat(compile.get("cpuLimit").asLong()).isEqualTo(30_000_000_000L);
        assertThat(compile.get("memoryLimit").asLong()).isEqualTo(1024L * 1024L * 1024L);
        assertThat(compile.get("procLimit").asLong()).isEqualTo(128L);

        JsonNode firstRun = runRequests.get(1).get("cmd").get(0);
        assertThat(firstRun.get("args").get(0).asString()).isEqualTo("/usr/lib/jvm/bin/java");
        assertThat(firstRun.get("args").get(1).asString()).isEqualTo("-Xmx384m");
        assertThat(firstRun.get("files").get(0).get("content").asString()).isEqualTo("1 2\n");
        assertThat(firstRun.get("copyIn").get("Main.class").get("fileId").asString())
                .isEqualTo("class-fid");
        assertThat(firstRun.get("cpuLimit").asLong()).isEqualTo(2_000_000_000L);
        assertThat(firstRun.get("clockLimit").asLong()).isEqualTo(5_000_000_000L);
        assertThat(firstRun.get("memoryLimit").asLong()).isEqualTo(512L * 1024L * 1024L);
        assertThat(firstRun.get("copyOutCached")).hasSize(2);

        // Every cached artefact is released, including the class file of the compile stage.
        assertThat(deletedFiles).contains("out-1", "out-2", "class-fid");
    }

    @Test
    void theFirstNonAcPointStopsTheRunAndLaterPointsAreNotReported() {
        replyCompiled();
        replyRun("Accepted", 0, "out-1");
        cachedFiles.put("out-1", utf8("99\n"));

        ExecutionOutcome outcome = service.execute(request(twoPassingPoints()));

        assertThat(outcome.status()).isEqualTo(ExecutionOutcome.FAILED);
        assertThat(outcome.executionFailureReason()).isNull();
        assertThat(outcome.cases()).hasSize(2);
        assertThat(outcome.cases()).allSatisfy(c ->
                assertThat(c.verdict()).isEqualTo(ExecutionVerdict.WA));
        // Compile plus exactly one point ran; the second point never reached the sandbox.
        assertThat(runRequests).hasSize(2);
    }

    @Test
    void aCompileFailureIsARoundLevelCompileErrorWithoutCaseVerdicts() {
        reply("""
                [{"status":"Nonzero Exit Status","exitStatus":1,"time":4483000000,"runTime":3162000000,
                  "memory":87162880,"procPeak":29,
                  "files":{"stderr":"Main.java:4: error: ';' expected"},"fileIds":{}}]
                """);

        ExecutionOutcome outcome = service.execute(request(twoPassingPoints()));

        assertThat(outcome.status()).isEqualTo(ExecutionOutcome.FAILED);
        assertThat(outcome.executionFailureReason()).startsWith(ExecutionOutcome.COMPILE_ERROR)
                .contains("error: ';' expected");
        assertThat(outcome.cases()).isEmpty();
        assertThat(outcome.compile().diagnostic()).contains("error: ';' expected");
        assertThat(runRequests).hasSize(1);
    }

    @Test
    void aSandboxThatRefusesTheRunFailsTheWholeExecutionInsteadOfInventingAVerdict() {
        replyStatus = 500;
        reply("{\"error\":\"boom\"}");

        SandboxException failure = catchThrowableOfType(
                () -> service.execute(request(twoPassingPoints())), SandboxException.class);

        assertThat(failure).isNotNull();
        assertThat(failure.stage()).isEqualTo(SandboxException.Stage.RUN);
        assertThat(failure.httpStatus()).isEqualTo(500);
    }

    @Test
    void anUnknownEnvironmentIsRejectedBeforeTheSandboxIsTouched() {
        ExecutionRequest request = new ExecutionRequest("42", "1000", 7, "a".repeat(64),
                ExecutionRequest.JAVA_21, "java-8-legacy", LIMITS,
                new com.jack.bytejudge.judge.execution.domain.ProgramSource(utf8("class Main {}")),
                twoPassingPoints());

        Throwable failure = catchThrowableOfType(() -> service.execute(request),
                UnknownEnvironmentException.class);

        assertThat(failure).isNotNull();
        assertThat(runRequests).isEmpty();
    }

    @Test
    void aPointWithoutCachedStdoutIsReadAsEmptyOutput() {
        replyCompiled();
        reply("""
                [{"status":"Accepted","exitStatus":0,"time":1000000,"runTime":2000000,
                  "memory":1000,"procPeak":13,"files":{},"fileIds":{}}]
                """);
        ExecutionPoint silent = new ExecutionPoint(1, "SAMPLE", 1, 1, 2, new byte[0], new byte[0]);

        ExecutionOutcome outcome = service.execute(new ExecutionRequest("42", "1000", 7,
                "a".repeat(64), ExecutionRequest.JAVA_21, ENVIRONMENT.id(), LIMITS,
                new com.jack.bytejudge.judge.execution.domain.ProgramSource(utf8("class Main {}")),
                List.of(silent)));

        assertThat(outcome.status()).isEqualTo(ExecutionOutcome.PASSED);
        assertThat(outcome.cases()).hasSize(2);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        if ("POST".equals(method) && "/run".equals(path)) {
            runRequests.add(json.readTree(exchange.getRequestBody().readAllBytes()));
            respond(exchange, replyStatus, runReplies.isEmpty() ? "[]" : runReplies.poll());
            return;
        }
        if ("GET".equals(method) && path.startsWith("/file/")) {
            byte[] content = cachedFiles.get(path.substring("/file/".length()));
            if (content == null) {
                respond(exchange, 404, "not found");
                return;
            }
            exchange.sendResponseHeaders(200, content.length);
            try (OutputStream body = exchange.getResponseBody()) {
                body.write(content);
            }
            exchange.close();
            return;
        }
        if ("DELETE".equals(method) && path.startsWith("/file/")) {
            deletedFiles.add(path.substring("/file/".length()));
            respond(exchange, 200, "");
            return;
        }
        respond(exchange, 404, "unexpected");
    }

    private int replyStatus = 200;

    private void reply(String body) {
        runReplies.add(body);
    }

    private void replyCompiled() {
        reply("""
                [{"status":"Accepted","exitStatus":0,"time":92000000,"runTime":361000000,
                  "memory":50331648,"procPeak":13,"files":{"stderr":""},
                  "fileIds":{"Main.class":"class-fid"}}]
                """);
    }

    private void replyRun(String status, int exitStatus, String stdoutFileId) {
        reply("[{\"status\":\"" + status + "\",\"exitStatus\":" + exitStatus
                + ",\"time\":92000000,\"runTime\":361000000,\"memory\":50331648,\"procPeak\":13,"
                + "\"files\":{},\"fileIds\":{\"stdout\":\"" + stdoutFileId + "\",\"stderr\":\"err\"}}]");
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = utf8(body);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        if (bytes.length == 0) {
            exchange.sendResponseHeaders(status, -1);
        } else {
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream responseBody = exchange.getResponseBody()) {
                responseBody.write(bytes);
            }
        }
        exchange.close();
    }

    private static ExecutionRequest request(List<ExecutionPoint> points) {
        return new ExecutionRequest("42", "1000", 7, "a".repeat(64), ExecutionRequest.JAVA_21,
                ENVIRONMENT.id(), LIMITS,
                new com.jack.bytejudge.judge.execution.domain.ProgramSource(
                        utf8("class Main { public static void main(String[] a) {} }")),
                points);
    }

    private static List<ExecutionPoint> twoPassingPoints() {
        return List.of(
                new ExecutionPoint(1, "SAMPLE", 1, 3, 4, utf8("1 2\n"), utf8("3\n")),
                new ExecutionPoint(2, "HIDDEN", 2, 1, 2, utf8("100000000000 200000000000\n"),
                        utf8("300000000000\n")));
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
