package com.jack.bytejudge.submission.submission.infrastructure.client;

import com.jack.bytejudge.submission.submission.application.port.ExecutionMaterial;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** The submission client must send the frozen execution shape: paired points and a verified program. */
class HttpJudgeSubmissionClientTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String CREDENTIAL = "x".repeat(40);

    private HttpServer stub;
    private AtomicReference<String> capturedBody;

    @BeforeEach
    void startStub() throws IOException {
        capturedBody = new AtomicReference<>();
        stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext("/internal/v1/executions", exchange -> {
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] answer = ("{\"code\":0,\"data\":{\"status\":\"FAILED\","
                    + "\"executionFailureReason\":null,\"cases\":[{\"verdict\":\"AC\"},{\"verdict\":\"WA\"}]}}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        stub.start();
    }

    @AfterEach
    void stopStub() {
        stub.stop(0);
    }

    @Test
    void bodyUsesDistinctFrozenCaseNumbersAndTheProgramsOwnDigest() {
        var program = "class Main {}".getBytes(StandardCharsets.UTF_8);
        String programDigest = sha256(program);
        String sourceBase64 = java.util.Base64.getEncoder().encodeToString(program);
        var material = new ExecutionMaterial(500L, "a".repeat(64), "JAVA_21", "java21-test",
                2000, 5000, 256, programDigest, program.length, sourceBase64,
                List.of(new ExecutionMaterial.Point("HIDDEN", 1,
                        java.util.Base64.getEncoder().encodeToString("1 2\n".getBytes(StandardCharsets.UTF_8)),
                        java.util.Base64.getEncoder().encodeToString("3\n".getBytes(StandardCharsets.UTF_8)))));
        var client = new HttpJudgeSubmissionClient(
                java.net.URI.create("http://127.0.0.1:" + stub.getAddress().getPort()
                        + "/internal/v1/executions"),
                "problem", CREDENTIAL, Duration.ofSeconds(5));

        var verdict = client.execute(42L, 1000L, material, sourceBase64);

        assertThat(verdict.verdict()).isEqualTo("WA");
        var body = JSON.readTree(capturedBody.get());
        assertThat(body.path("problemId").asString()).isEqualTo("1000");
        assertThat(body.path("roundId").asString()).isEqualTo("42");
        assertThat(body.path("program").path("contentDigest").asString()).isEqualTo(programDigest);
        assertThat(body.path("program").path("byteSize").asLong()).isEqualTo(program.length);
        var point = body.path("points").get(0);
        assertThat(point.path("inputCaseNo").asInt()).isNotEqualTo(point.path("expectedOutputCaseNo").asInt());
        assertThat(point.path("family").asString()).isEqualTo("HIDDEN");
    }

    private static String sha256(byte[] bytes) {
        try {
            return java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
