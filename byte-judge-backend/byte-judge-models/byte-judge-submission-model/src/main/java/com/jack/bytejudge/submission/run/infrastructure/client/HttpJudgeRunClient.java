package com.jack.bytejudge.submission.run.infrastructure.client;

import com.jack.bytejudge.submission.run.application.port.JudgeRunClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * Posts one user run to the judge over HTTP. The service identity is sent in dedicated internal
 * headers and never comes from a browser request; a non-2xx answer is a fault, not a verdict.
 */
public final class HttpJudgeRunClient implements JudgeRunClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http;
    private final URI endpoint;
    private final String serviceName;
    private final String credential;

    public HttpJudgeRunClient(URI endpoint, String serviceName, String credential,
                              Duration timeout) {
        if (credential == null || credential.length() < 32 || credential.contains("${")) {
            throw new IllegalStateException("The user-run internal credential must be at least 32 characters.");
        }
        this.endpoint = endpoint;
        this.serviceName = serviceName;
        this.credential = credential;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public RunResult execute(RunRequest request) {
        String body = JSON.writeValueAsString(Map.of(
                "runId", Long.toString(request.runId()),
                "environmentId", request.environmentId(),
                "limits", Map.of("cpuTimeMs", request.cpuTimeMs(), "wallTimeMs", request.wallTimeMs(),
                        "memoryMiB", request.memoryMiB()),
                "sourceBase64", request.sourceBase64(),
                "inputBase64", request.inputBase64()));
        HttpRequest httpRequest = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(90))
                .header("Content-Type", "application/json")
                .header("X-Internal-Service", serviceName)
                .header("X-Internal-Credential", credential)
                .header("X-Request-ID", "run-" + request.runId())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(httpRequest, HttpResponse.BodyHandlers.ofString());
        } catch (IOException interrupted) {
            throw new JudgeUnavailableException("The judge could not be reached.", interrupted);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new JudgeUnavailableException("The judge call was interrupted.", interrupted);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new JudgeUnavailableException("The judge rejected the run: HTTP " + response.statusCode());
        }
        try {
            var envelope = JSON.readTree(response.body());
            if (envelope.path("code").asInt(-1) != 0) {
                throw new JudgeUnavailableException("The judge returned a failed envelope.");
            }
            var node = envelope.path("data");
            String status = node.path("status").asString();
            if (!java.util.Set.of("RUN_COMPLETED", "COMPILE_ERROR", "RUNTIME_ERROR",
                    "RESOURCE_LIMIT", "SYSTEM_ERROR").contains(status)) {
                throw new JudgeUnavailableException("The judge returned an unknown run status.");
            }
            return new RunResult(status, node.path("stdout").asString(),
                    node.path("stderr").asString(), node.path("stdoutTruncated").asBoolean(),
                    node.path("stderrTruncated").asBoolean());
        } catch (JudgeUnavailableException fault) {
            throw fault;
        } catch (RuntimeException malformed) {
            throw new JudgeUnavailableException("The judge returned an unreadable run result.", malformed);
        }
    }

    /** Judge faults are server-side failures; a run must not be reported as a user verdict. */
    public static final class JudgeUnavailableException extends RuntimeException {
        public JudgeUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }

        public JudgeUnavailableException(String message) {
            super(message);
        }
    }
}
