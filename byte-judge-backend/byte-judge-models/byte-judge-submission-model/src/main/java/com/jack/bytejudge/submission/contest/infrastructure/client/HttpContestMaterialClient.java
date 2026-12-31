package com.jack.bytejudge.submission.contest.infrastructure.client;

import com.jack.bytejudge.common.web.InternalCallGuard;
import com.jack.bytejudge.submission.contest.application.port.ContestMaterialClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Internal, credential-protected read of the contest service's frozen execution material. */
public final class HttpContestMaterialClient implements ContestMaterialClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String CALLER = "submission";

    private final URI contestBaseUrl;
    private final String credential;
    private final HttpClient http;
    private final Duration timeout;

    public HttpContestMaterialClient(URI contestBaseUrl, String credential, Duration timeout) {
        if (credential == null || credential.length() < 32 || credential.contains("${")) {
            throw new IllegalStateException("The contest submission material credential must be configured.");
        }
        this.contestBaseUrl = contestBaseUrl;
        this.credential = credential;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public ContestMaterial fetch(long contestId, int position, long versionId) {
        URI uri = contestBaseUrl.resolve("/internal/v1/contests/" + contestId
                + "/problems/" + position + "/material?versionId=" + versionId);
        var request = HttpRequest.newBuilder(uri).timeout(timeout)
                .header(InternalCallGuard.CALLER_HEADER, CALLER)
                .header(InternalCallGuard.CREDENTIAL_HEADER, credential)
                .GET().build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode envelope = JSON.readTree(response.body());
            if (response.statusCode() < 200 || response.statusCode() >= 300
                    || envelope == null || envelope.path("code").asInt(-1) != 0) {
                throw new IllegalStateException("Contest material is unavailable.");
            }
            JsonNode d = envelope.path("data");
            List<Point> points = new ArrayList<>();
            for (JsonNode p : d.path("points")) {
                points.add(new Point(p.path("family").asString(), p.path("caseOrder").asInt(),
                        p.path("inputBase64").asString(), p.path("expectedOutputBase64").asString(),
                        p.path("inputDigest").asString(), p.path("expectedOutputDigest").asString()));
            }
            return new ContestMaterial(d.path("versionId").asLong(), d.path("language").asString(),
                    d.path("environmentId").asString(), d.path("contentDigest").asString(),
                    d.path("cpuTimeMs").isNull() ? 2000 : d.path("cpuTimeMs").asInt(),
                    d.path("wallTimeMs").isNull() ? 5000 : d.path("wallTimeMs").asInt(),
                    d.path("memoryMiB").isNull() ? 256 : d.path("memoryMiB").asInt(),
                    d.path("validationProgramDigest").asString(),
                    d.path("validationProgramByteSize").asLong(),
                    d.path("validationProgramBase64").asString(), List.copyOf(points));
        } catch (Exception failure) {
            throw new IllegalStateException("Contest material could not be read.", failure);
        }
    }
}
