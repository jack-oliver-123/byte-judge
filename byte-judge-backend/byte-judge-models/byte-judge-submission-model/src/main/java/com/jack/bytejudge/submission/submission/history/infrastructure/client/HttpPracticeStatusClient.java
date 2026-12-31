package com.jack.bytejudge.submission.submission.history.infrastructure.client;

import com.jack.bytejudge.submission.submission.history.application.port.PracticeStatusClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Internal HTTP client used by the problem service; never trusts browser headers. */
public final class HttpPracticeStatusClient implements PracticeStatusClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX_IDS = 50;

    private final HttpClient http;
    private final URI endpoint;
    private final String serviceName;
    private final String credential;

    public HttpPracticeStatusClient(URI endpoint, String serviceName, String credential, Duration timeout) {
        if (credential == null || credential.length() < 32 || credential.contains("${")) {
            throw new IllegalStateException("The practice-status credential must be at least 32 characters.");
        }
        this.endpoint = endpoint;
        this.serviceName = serviceName;
        this.credential = credential;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public String status(long userId, long problemId) {
        Map<String, String> statuses = query(userId, List.of(Long.toString(problemId)));
        return statuses == null ? null : statuses.get(Long.toString(problemId));
    }

    @Override
    public Set<Long> matchingIds(long userId, String status, List<Long> visibleProblemIds) {
        Set<Long> matched = new java.util.HashSet<>();
        for (int start = 0; start < visibleProblemIds.size(); start += MAX_IDS) {
            List<String> batch = visibleProblemIds.subList(start,
                    Math.min(start + MAX_IDS, visibleProblemIds.size())).stream()
                    .map(id -> Long.toString(id)).toList();
            Map<String, String> statuses = query(userId, batch);
            if (statuses == null) {
                return null;
            }
            for (String id : batch) {
                if (status.equals(statuses.get(id))) {
                    matched.add(Long.parseLong(id));
                }
            }
        }
        return matched;
    }

    private Map<String, String> query(long userId, List<String> problemIds) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId);
        body.put("problemIds", problemIds);
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json")
                .header("X-Internal-Service", serviceName)
                .header("X-Internal-Credential", credential)
                .header("X-Request-ID", "practice-status-" + userId)
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body),
                        StandardCharsets.UTF_8)).build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return null;
            }
            var envelope = JSON.readTree(response.body());
            if (envelope.path("code").asInt(-1) != 0 || !envelope.path("data").isObject()) {
                return null;
            }
            Map<String, String> result = new LinkedHashMap<>();
            for (var entry : envelope.path("data").properties()) {
                String value = entry.getValue().asString();
                if (!"UNTRIED".equals(value) && !"ATTEMPTED".equals(value) && !"PASSED".equals(value)) {
                    return null;
                }
                result.put(entry.getKey(), value);
            }
            return result;
        } catch (IOException | RuntimeException failed) {
            return null;
        } catch (InterruptedException failed) {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
