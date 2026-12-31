package com.jack.bytejudge.problem.access.infrastructure.client;

import com.jack.bytejudge.problem.access.application.port.PracticeStatusProvider;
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

/** Internal HTTP client for the submission service's practice-status authority. */
public final class HttpPracticeStatusProvider implements PracticeStatusProvider {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> STATUSES = Set.of("UNTRIED", "ATTEMPTED", "PASSED");

    private final HttpClient http;
    private final org.springframework.cloud.client.loadbalancer.LoadBalancerClient loadBalancer;
    private final String serviceId;
    private final String serviceName;
    private final String credential;

    public HttpPracticeStatusProvider(
            org.springframework.cloud.client.loadbalancer.LoadBalancerClient loadBalancer,
            String serviceId, String serviceName, String credential, Duration timeout) {
        if (credential == null || credential.length() < 32 || credential.contains("${")) {
            throw new IllegalStateException("The practice-status credential must be at least 32 characters.");
        }
        this.loadBalancer = loadBalancer;
        this.serviceId = serviceId;
        this.serviceName = serviceName;
        this.credential = credential;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public String status(long userId, long problemId) {
        Map<String, String> result = query(userId, List.of(Long.toString(problemId)));
        return result == null ? null : result.get(Long.toString(problemId));
    }

    @Override
    public Set<Long> matchingIds(long userId, String status, List<Long> visibleProblemIds) {
        if (visibleProblemIds.isEmpty()) {
            return Set.of();
        }
        Map<String, String> result = query(userId,
                visibleProblemIds.stream().map(id -> Long.toString(id)).toList());
        if (result == null) {
            return null;
        }
        Set<Long> matched = new java.util.HashSet<>();
        for (Long id : visibleProblemIds) {
            if (status.equals(result.get(Long.toString(id)))) {
                matched.add(id);
            }
        }
        return matched;
    }

    private Map<String, String> query(long userId, List<String> problemIds) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId);
        body.put("problemIds", problemIds);
        var instance = loadBalancer.choose(serviceId);
        if (instance == null) {
            return null;
        }
        HttpRequest request = HttpRequest.newBuilder(instance.getUri().resolve("/internal/v1/practice-status"))
                .timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json")
                .header("X-Internal-Service", serviceName)
                .header("X-Internal-Credential", credential)
                .header("X-Request-ID", "practice-status-" + userId)
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body),
                        StandardCharsets.UTF_8)).build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return null;
            }
            var envelope = JSON.readTree(response.body());
            if (envelope.path("code").asInt(-1) != 0 || !envelope.path("data").isObject()) {
                return null;
            }
            Map<String, String> result = new LinkedHashMap<>();
            for (var entry : envelope.path("data").properties()) {
                String value = entry.getValue().asString();
                if (!STATUSES.contains(value)) {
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
