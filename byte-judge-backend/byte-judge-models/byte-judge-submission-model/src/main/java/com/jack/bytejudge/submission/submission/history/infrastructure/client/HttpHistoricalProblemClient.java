package com.jack.bytejudge.submission.submission.history.infrastructure.client;

import com.jack.bytejudge.submission.submission.domain.SubmissionNotFoundException;
import com.jack.bytejudge.submission.submission.history.application.port.HistoricalProblemClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Internal HTTP client for verified historical problem statements. */
public final class HttpHistoricalProblemClient implements HistoricalProblemClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http;
    private final URI baseUrl;
    private final String serviceName;
    private final String credential;

    public HttpHistoricalProblemClient(URI baseUrl, String serviceName, String credential, Duration timeout) {
        if (credential == null || credential.length() < 32 || credential.contains("${")) {
            throw new IllegalStateException("The historical problem credential must be at least 32 characters.");
        }
        this.baseUrl = baseUrl;
        this.serviceName = serviceName;
        this.credential = credential;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public HistoricalProblem read(long problemId, long versionId) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(
                        baseUrl.toString().replaceAll("/$", "")
                                + "/internal/v1/problems/" + problemId + "/versions/" + versionId))
                .timeout(Duration.ofSeconds(5)).GET()
                .header("X-Internal-Service", serviceName)
                .header("X-Internal-Credential", credential)
                .header("X-Request-ID", "historical-" + versionId)
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException fault) {
            throw new SubmissionNotFoundException();
        } catch (InterruptedException fault) {
            Thread.currentThread().interrupt();
            throw new SubmissionNotFoundException();
        }
        if (response.statusCode() != 200) {
            throw new SubmissionNotFoundException();
        }
        try {
            var envelope = JSON.readTree(response.body());
            if (envelope.path("code").asInt(-1) != 0) {
                throw new SubmissionNotFoundException();
            }
            var data = envelope.path("data");
            List<Sample> samples = new ArrayList<>();
            for (var sample : data.path("samples")) {
                String kind = sample.path("kind").asString();
                if (!"SAMPLE_INPUT".equals(kind) && !"SAMPLE_OUTPUT".equals(kind)) {
                    throw new SubmissionNotFoundException();
                }
                samples.add(new Sample(kind, sample.path("caseOrder").asInt(),
                        sample.path("content").asString()));
            }
            List<String> tags = new ArrayList<>();
            for (var tag : data.path("tags")) {
                tags.add(tag.asString());
            }
            Integer cpu = data.path("timeLimitCpuMs").isNull() ? null : data.path("timeLimitCpuMs").asInt();
            Integer wall = data.path("timeLimitWallMs").isNull() ? null : data.path("timeLimitWallMs").asInt();
            Integer memory = data.path("memoryLimitMiB").isNull() ? null : data.path("memoryLimitMiB").asInt();
            return new HistoricalProblem(data.path("versionId").asLong(), data.path("versionNo").asInt(),
                    data.path("title").asString(), data.path("difficulty").asString(),
                    List.copyOf(tags), data.path("statement").asString(),
                    data.path("inputDescription").asString(), data.path("outputDescription").asString(),
                    cpu, wall, memory, data.path("language").asString(), List.copyOf(samples));
        } catch (RuntimeException malformed) {
            throw new SubmissionNotFoundException();
        }
    }
}
