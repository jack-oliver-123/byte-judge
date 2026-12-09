package com.jack.bytejudge.judge.execution.interfaces.http;

import com.jack.bytejudge.judge.execution.application.ExecutionEnvironmentRegistry;
import com.jack.bytejudge.judge.execution.application.ExecutionRequestMapper;
import com.jack.bytejudge.judge.execution.application.ValidationExecutionService;
import com.jack.bytejudge.judge.execution.domain.JudgeEnvironment;
import com.jack.bytejudge.judge.execution.domain.VerdictClassifier;
import com.jack.bytejudge.judge.sandbox.HttpGoJudgeClient;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The HTTP layer of the execution endpoint: internal identity first, then the frozen error contract.
 * The sandbox is a local stub, so the only thing under test is the boundary itself.
 */
class ExecutionControllerTest {

    private static final String CREDENTIAL = "judge-test-credential-0123456789012345678901";
    private static final JudgeEnvironment ENVIRONMENT = new JudgeEnvironment("java21-test",
            "/usr/lib/jvm/bin/javac", "/usr/lib/jvm/bin/java", "Main.java", "Main",
            List.of("-XX:+UseSerialGC"), 75);

    private final Deque<String> runReplies = new ArrayDeque<>();
    private final Map<String, byte[]> files = Map.of("out-1", "3\n".getBytes(StandardCharsets.UTF_8));

    private HttpServer stub;
    private MockMvc mvc;

    @BeforeEach
    void setUp() throws IOException {
        stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext("/", this::handle);
        stub.start();
        URI baseUrl = URI.create("http://127.0.0.1:" + stub.getAddress().getPort());
        HttpGoJudgeClient sandbox = new HttpGoJudgeClient(baseUrl, Duration.ofSeconds(2),
                Duration.ofSeconds(5));
        ExecutionController controller = new ExecutionController(
                new InternalCallGuard(Map.of("problem", CREDENTIAL)),
                new ExecutionRequestMapper(1024 * 1024),
                new ValidationExecutionService(sandbox, sandbox,
                        new ExecutionEnvironmentRegistry(List.of(ENVIRONMENT)), new VerdictClassifier()));
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new ExecutionErrorAdvice())
                .addFilters(new InternalRequestFilter())
                .build();
    }

    @AfterEach
    void tearDown() {
        stub.stop(0);
    }

    @Test
    void aCallWithoutTheInternalIdentityIsRejectedBeforeTheBodyIsRead() throws Exception {
        mvc.perform(post("/internal/v1/executions").contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40100))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void aWrongCredentialIsRejected() throws Exception {
        mvc.perform(post("/internal/v1/executions").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Internal-Service", "problem")
                        .header("X-Internal-Credential", "wrong-credential-0123456789012345678901")
                        .content(body()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40100));
    }

    @Test
    void anAcceptedCallReturnsTheVerdictsInTheSharedEnvelope() throws Exception {
        runReplies.add("""
                [{"status":"Accepted","exitStatus":0,"time":92000000,"runTime":361000000,
                  "memory":50331648,"procPeak":13,"files":{},"fileIds":{"Main.class":"class-fid"}}]
                """);
        runReplies.add("""
                [{"status":"Accepted","exitStatus":0,"time":92000000,"runTime":361000000,
                  "memory":50331648,"procPeak":13,"files":{},"fileIds":{"stdout":"out-1"}}]
                """);

        mvc.perform(post("/internal/v1/executions").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Internal-Service", "problem")
                        .header("X-Internal-Credential", CREDENTIAL)
                        .header("X-Request-ID", "correlation-1")
                        .content(body()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Request-ID", "correlation-1"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.roundId").value("42"))
                .andExpect(jsonPath("$.data.status").value("PASSED"))
                .andExpect(jsonPath("$.data.cases.length()").value(2))
                .andExpect(jsonPath("$.data.cases[0].caseNo").value(3))
                .andExpect(jsonPath("$.data.cases[0].verdict").value("AC"));
    }

    @Test
    void anUnknownEnvironmentIsABadRequest() throws Exception {
        mvc.perform(post("/internal/v1/executions").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Internal-Service", "problem")
                        .header("X-Internal-Credential", CREDENTIAL)
                        .content(body().replace("java21-test", "java-8-legacy")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));
    }

    @Test
    void aSandboxThatRefusesTheCallIsServiceUnavailableAndCarriesNoVerdict() throws Exception {
        runReplies.add("{}");
        runReplies.clear();
        refusingSandbox = true;

        mvc.perform(post("/internal/v1/executions").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Internal-Service", "problem")
                        .header("X-Internal-Credential", CREDENTIAL)
                        .content(body()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(50300))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    private boolean refusingSandbox;

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if ("POST".equals(exchange.getRequestMethod()) && "/run".equals(path)) {
            exchange.getRequestBody().readAllBytes();
            if (refusingSandbox) {
                respond(exchange, 500, "{\"error\":\"boom\"}");
                return;
            }
            respond(exchange, 200, runReplies.isEmpty() ? "[]" : runReplies.poll());
            return;
        }
        if ("GET".equals(exchange.getRequestMethod()) && path.startsWith("/file/")) {
            byte[] content = files.get(path.substring("/file/".length()));
            if (content == null) {
                respond(exchange, 404, "missing");
                return;
            }
            exchange.sendResponseHeaders(200, content.length);
            try (OutputStream body = exchange.getResponseBody()) {
                body.write(content);
            }
            exchange.close();
            return;
        }
        respond(exchange, 200, "");
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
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

    private static String body() {
        return """
                {"roundId":"42","problemId":"1000","draftRevision":7,"contentDigest":"%s",
                 "language":"JAVA_21","environmentId":"java21-test",
                 "limits":{"cpuTimeMs":2000,"wallTimeMs":5000,"memoryMiB":512},
                 "program":{"contentDigest":"%s","byteSize":14,"sourceBase64":"%s"},
                 "points":[{"pointNo":1,"family":"SAMPLE","caseOrder":1,"inputCaseNo":3,
                            "expectedOutputCaseNo":4,"inputBase64":"MSAyCg==",
                            "expectedOutputBase64":"Mwo="}]}
                """.formatted("a".repeat(64), sha256("class Main { }"), base64("class Main { }"));
    }

    private static String base64(String value) {
        return java.util.Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest
                    .getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
