package com.jack.bytejudge.common.web;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Objects;

/**
 * Shared outbound transport for the user service's internal identity verification protocol.
 * Each caller supplies its own private credential and timeout configuration; no browser cookie or
 * client identity header is forwarded. Callers remain responsible for authorization, audit and for
 * deciding how a rejected or interrupted verification affects their own request.
 */
public final class InternalIdentityTransport {
    public static final String VERIFY_PATH = "/internal/v1/identity/verify";

    private final LoadBalancerClient loadBalancer;
    private final String serviceId;
    private final IdentityVerificationClient client;

    public InternalIdentityTransport(LoadBalancerClient loadBalancer, String serviceId, String caller,
                                     String credential, Duration connectTimeout, Duration readTimeout) {
        this(Objects.requireNonNull(loadBalancer, "loadBalancer"),
                Objects.requireNonNull(serviceId, "serviceId"), Objects.requireNonNull(caller, "caller"),
                Objects.requireNonNull(credential, "credential"), connectTimeout, readTimeout,
                "Internal service credential");
    }

    public InternalIdentityTransport(LoadBalancerClient loadBalancer, String serviceId, String caller,
                                     String credential, Duration connectTimeout, Duration readTimeout,
                                     String credentialProperty) {
        if (credential == null || credential.length() < 32) {
            throw new IllegalStateException(credentialProperty + " must be at least 32 characters.");
        }
        this.loadBalancer = Objects.requireNonNull(loadBalancer, "loadBalancer");
        this.serviceId = Objects.requireNonNull(serviceId, "serviceId");
        Objects.requireNonNull(caller, "caller");
        if (connectTimeout == null || readTimeout == null
                || connectTimeout.isZero() || connectTimeout.isNegative()
                || readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalStateException("Identity verification timeouts must be positive.");
        }
        var http = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        var restClient = RestClient.builder().requestFactory(factory)
                .defaultHeader("X-Internal-Service", caller)
                .defaultHeader("X-Internal-Credential", credential)
                .build();
        this.client = HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient))
                .build().createClient(IdentityVerificationClient.class);
    }

    /**
     * Performs one verification call, using a freshly resolved user-service instance. The request
     * identifier is propagated for downstream correlation. The caller receives a snapshot of the
     * typed response envelope after the common protocol checks; no user-service class crosses a
     * service boundary.
     */
    public Verification verify(String sessionId, String path, String requestId) {
        ServiceInstance instance = loadBalancer.choose(serviceId);
        if (instance == null) {
            throw new IllegalStateException("No user service instance is available for identity verification.");
        }
        URI endpoint = instance.getUri().resolve(VERIFY_PATH);
        try {
            var response = client.verify(endpoint, requestId, new VerificationRequest(sessionId, path));
            if (response == null || response.code() != 0 || response.data() == null) {
                throw new IllegalStateException("The identity verification response is invalid.");
            }
            return new Verification(200, response.data());
        } catch (RestClientResponseException rejected) {
            return new Verification(rejected.getStatusCode().value(), null);
        }
    }

    /** Shared wire contract for the internal identity verification endpoint. */
    interface IdentityVerificationClient {
        @PostExchange(contentType = MediaType.APPLICATION_JSON_VALUE)
        VerificationResponse verify(URI endpoint, @RequestHeader("X-Request-ID") String requestId,
                                    @RequestBody VerificationRequest request);
    }

    record VerificationRequest(String sessionId, String path) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record VerificationResponse(int code, SafeIdentity data) { }

    public record SafeIdentity(String userId, String account, String role) { }

    /** The HTTP decision plus the identity fields only when the decision allowed the request. */
    public record Verification(int status, SafeIdentity identity) {
        public String role() {
            return identity == null ? null : identity.role();
        }

        public boolean hasSupportedRole() {
            String role = role();
            return "admin".equals(role) || "user".equals(role);
        }
    }
}
