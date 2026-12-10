package com.jack.bytejudge.submission.submission.infrastructure.client;

import com.jack.bytejudge.submission.submission.application.port.ExecutionMaterial;
import com.jack.bytejudge.submission.submission.application.port.ProblemMaterialClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/** Reads frozen execution material with a dedicated internal identity, never a browser session. */
public final class HttpProblemMaterialClient implements ProblemMaterialClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http;
    private final URI baseUrl;
    private final String serviceName;
    private final String credential;

    public HttpProblemMaterialClient(URI baseUrl, String serviceName, String credential, Duration timeout) {
        if (credential == null || credential.length() < 32 || credential.contains("${")) {
            throw new IllegalStateException("The execution-material credential must be at least 32 characters.");
        }
        this.baseUrl = baseUrl;
        this.serviceName = serviceName;
        this.credential = credential;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public ExecutionMaterial fetch(long problemId) {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(baseUrl.toString().replaceAll("/$", "")
                                + "/internal/v1/problems/" + problemId + "/execution-material"))
                .timeout(Duration.ofSeconds(15)).GET()
                .header("X-Internal-Service", serviceName)
                .header("X-Internal-Credential", credential)
                .header("X-Request-ID", "material-" + problemId)
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException fault) {
            throw new ExecutionInfrastructureException("The problem service could not be reached.", fault);
        } catch (InterruptedException fault) {
            Thread.currentThread().interrupt();
            throw new ExecutionInfrastructureException("The material call was interrupted.", fault);
        }
        if (response.statusCode() != 200) {
            throw new ExecutionInfrastructureException("Material unavailable: HTTP " + response.statusCode());
        }
        try {
            var envelope = JSON.readTree(response.body());
            if (envelope.path("code").asInt(-1) != 0) {
                throw new ExecutionInfrastructureException("The problem service returned a failed envelope.");
            }
            var data = envelope.path("data");
            List<ExecutionMaterial.Point> points = new java.util.ArrayList<>();
            for (var point : data.path("points")) {
                points.add(new ExecutionMaterial.Point(point.path("family").asString(),
                        point.path("caseOrder").asInt(), point.path("inputBase64").asString(),
                        point.path("expectedOutputBase64").asString()));
            }
            return new ExecutionMaterial(data.path("versionId").asLong(),
                    data.path("contentDigest").asString(), data.path("language").asString(),
                    data.path("environmentId").asString(), data.path("cpuTimeMs").asInt(),
                    data.path("wallTimeMs").asInt(), data.path("memoryMiB").asInt(),
                    data.path("programDigest").asString(), data.path("programByteSize").asLong(),
                    data.path("programBase64").asString(), List.copyOf(points));
        } catch (ExecutionInfrastructureException fault) {
            throw fault;
        } catch (RuntimeException malformed) {
            throw new ExecutionInfrastructureException("The material response could not be read.", malformed);
        }
    }

    /** A fault is never a verdict: the submission stays in a non-terminal state for retry. */
    public static final class ExecutionInfrastructureException extends RuntimeException {
        public ExecutionInfrastructureException(String message, Throwable cause) {
            super(message, cause);
        }

        public ExecutionInfrastructureException(String message) {
            super(message);
        }
    }
}
