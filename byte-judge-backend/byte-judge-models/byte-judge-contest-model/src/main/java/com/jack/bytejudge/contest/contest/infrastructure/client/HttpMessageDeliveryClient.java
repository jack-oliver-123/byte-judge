package com.jack.bytejudge.contest.contest.infrastructure.client;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.InternalCallGuard;
import com.jack.bytejudge.contest.contest.application.port.MessageDeliveryClient;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/** Direct internal delivery to user service's 008 contest-messages contract. */
public final class HttpMessageDeliveryClient implements MessageDeliveryClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<ApiResponse<Void>> RESPONSE = new TypeReference<>() { };
    private static final String CALLER = "contest";

    private final ServiceUriResolver resolver;
    private final String credential;
    private final HttpClient http;
    private final Duration timeout;

    public HttpMessageDeliveryClient(ServiceUriResolver resolver, String credential, Duration timeout) {
        if (credential == null || credential.isBlank() || credential.contains("${")) {
            throw new IllegalStateException("BYTE_JUDGE_INTERNAL_CONTEST_CREDENTIAL is required.");
        }
        this.resolver = resolver;
        this.credential = credential;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public boolean deliver(String eventType, long recipientId, long contestId, long objectRevision) {
        String body = JSON.writeValueAsString(Map.of(
                "recipientId", Long.toString(recipientId),
                "eventType", eventType,
                "contestId", Long.toString(contestId),
                "objectRevision", Long.toString(objectRevision)));
        var request = HttpRequest.newBuilder(resolver.resolve("/internal/v1/contest-messages"))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header(InternalCallGuard.CALLER_HEADER, CALLER)
                .header(InternalCallGuard.CREDENTIAL_HEADER, credential)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return false;
            }
            ApiResponse<Void> envelope = JSON.readValue(response.body(), RESPONSE);
            return envelope != null && envelope.code() == 0;
        } catch (Exception failure) {
            return false; // retry through the outbox; never fail the business transaction
        }
    }
}
