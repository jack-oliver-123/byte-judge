package com.jack.bytejudge.problem.admin.infrastructure.client;

import com.jack.bytejudge.common.web.InternalIdentityTransport;
import com.jack.bytejudge.problem.admin.application.port.IdentityVerifier;
import com.jack.bytejudge.problem.admin.domain.IdentityAccessDeniedException;
import com.jack.bytejudge.problem.admin.domain.model.VerifiedIdentity;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;

import java.time.Duration;
import java.util.Optional;

/**
 * Problem-service adapter over the shared verification transport. It preserves this caller's
 * fail-closed mapping: an unauthenticated session is empty, a denied authority is a distinct
 * exception for audit, any other interruption is unavailable, and a success is accepted only after
 * the complete problem-side identity fields are validated.
 */
public final class RestIdentityVerifier implements IdentityVerifier {
    private final InternalIdentityTransport transport;

    public RestIdentityVerifier(LoadBalancerClient loadBalancer, String serviceId, String credential,
                                Duration connectTimeout, Duration readTimeout) {
        if (credential == null || credential.length() < 32) {
            throw new IllegalStateException(
                    "byte-judge.identity.problem-credential must be at least 32 characters.");
        }
        this.transport = new InternalIdentityTransport(loadBalancer, serviceId, "problem",
                credential, connectTimeout, readTimeout);
    }

    @Override
    public Optional<VerifiedIdentity> verify(String sessionId, String path, String requestId) {
        InternalIdentityTransport.Verification response = transport.verify(sessionId, path, requestId);
        if (response.status() != 200) {
            if (response.status() == 401) {
                return Optional.empty();
            }
            if (response.status() == 403) {
                throw new IdentityAccessDeniedException();
            }
            throw new IllegalStateException("Identity verification could not complete.");
        }
        InternalIdentityTransport.SafeIdentity data = response.identity();
        long userId;
        try {
            userId = Long.parseLong(data.userId());
        } catch (NumberFormatException malformed) {
            throw new IllegalStateException("The identity verification response is invalid.");
        }
        if (userId <= 0 || data.account() == null
                || !data.account().matches("[a-z0-9_]{4,32}")
                || !("admin".equals(data.role()) || "user".equals(data.role()))) {
            throw new IllegalStateException("The identity verification response is invalid.");
        }
        return Optional.of(new VerifiedIdentity(userId, data.account(), data.role()));
    }
}
