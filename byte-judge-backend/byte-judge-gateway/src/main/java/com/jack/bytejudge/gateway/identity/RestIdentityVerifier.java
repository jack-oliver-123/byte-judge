package com.jack.bytejudge.gateway.identity;

import com.jack.bytejudge.common.web.InternalIdentityTransport;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;

import java.time.Duration;

/**
 * Gateway adapter over the shared verification transport. It applies only the gateway's own
 * role-based entry decision; the shared client carries this service's private credential and no
 * browser cookies or client identity headers.
 */
public final class RestIdentityVerifier implements IdentityVerifier {
    private final InternalIdentityTransport transport;

    public RestIdentityVerifier(LoadBalancerClient loadBalancer, String serviceId, String credential,
                                Duration connectTimeout, Duration readTimeout) {
        if (credential == null || credential.length() < 32) {
            throw new IllegalStateException(
                    "byte-judge.internal.gateway-credential must be at least 32 characters.");
        }
        this.transport = new InternalIdentityTransport(loadBalancer, serviceId, "gateway",
                credential, connectTimeout, readTimeout);
    }

    @Override
    public VerificationResult verify(String sessionId, String path, String requestId) {
        InternalIdentityTransport.Verification response = transport.verify(sessionId, path, requestId);
        if (response.status() == 200) {
            String role = response.role();
            if ("admin".equals(role) || "user".equals(role)) {
                return new VerificationResult(200, role);
            }
            throw new IllegalStateException("The identity verification response is invalid.");
        }
        return new VerificationResult(response.status(), null);
    }
}
