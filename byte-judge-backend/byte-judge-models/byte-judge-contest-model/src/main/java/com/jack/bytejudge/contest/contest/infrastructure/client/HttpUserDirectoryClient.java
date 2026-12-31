package com.jack.bytejudge.contest.contest.infrastructure.client;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.InternalCallGuard;
import com.jack.bytejudge.contest.contest.application.port.UserDirectoryClient;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Fetches public display names only; never receives or returns phone/account/password fields. */
public final class HttpUserDirectoryClient implements UserDirectoryClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<ApiResponse<Map<String, String>>> RESPONSE = new TypeReference<>() { };
    private static final String CALLER = "contest";

    private final ServiceUriResolver resolver;
    private final String credential;
    private final HttpClient http;
    private final Duration timeout;

    public HttpUserDirectoryClient(ServiceUriResolver resolver, String credential, Duration timeout) {
        this.resolver = resolver;
        this.credential = credential;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public Map<Long, String> displayNames(List<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        String body = JSON.writeValueAsString(Map.of("userIds",
                userIds.stream().map(id -> Long.toString(id)).limit(200).toList()));
        var request = HttpRequest.newBuilder(resolver.resolve("/internal/v1/contest-display-names"))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header(InternalCallGuard.CALLER_HEADER, CALLER)
                .header(InternalCallGuard.CREDENTIAL_HEADER, credential)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return Map.of(); // display names are cosmetic; fail soft, never leak other fields
            }
            ApiResponse<Map<String, String>> envelope = JSON.readValue(response.body(), RESPONSE);
            Map<Long, String> names = new HashMap<>();
            if (envelope != null && envelope.code() == 0 && envelope.data() != null) {
                envelope.data().forEach((id, name) -> {
                    try {
                        names.put(Long.parseLong(id), name);
                    } catch (NumberFormatException ignored) {
                        // ignore malformed key
                    }
                });
            }
            return names;
        } catch (Exception failure) {
            return Map.of();
        }
    }
}
