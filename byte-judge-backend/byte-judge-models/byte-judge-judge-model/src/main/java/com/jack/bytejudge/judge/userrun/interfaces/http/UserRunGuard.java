package com.jack.bytejudge.judge.userrun.interfaces.http;

import jakarta.servlet.http.HttpServletRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Dedicated credential check for the user-run endpoint. It is separate from the publish-validation
 * guard so the two caller identities cannot be confused or substituted, without changing the
 * frozen controller's guard bean.
 */
public final class UserRunGuard {
    static final String CALLER_HEADER = "X-Internal-Service";
    static final String CREDENTIAL_HEADER = "X-Internal-Credential";

    private final String serviceName;
    private final byte[] credential;

    public UserRunGuard(String serviceName, String credential) {
        if (serviceName == null || serviceName.isBlank()
                || credential == null || credential.length() < 32 || credential.contains("${")) {
            throw new IllegalStateException("The user-run internal identity must be configured.");
        }
        this.serviceName = serviceName;
        this.credential = credential.getBytes(StandardCharsets.UTF_8);
    }

    public boolean accepts(HttpServletRequest request) {
        return serviceName.equals(request.getHeader(CALLER_HEADER))
                && MessageDigest.isEqual(credential,
                        request.getHeader(CREDENTIAL_HEADER) == null
                                ? new byte[0]
                                : request.getHeader(CREDENTIAL_HEADER).getBytes(StandardCharsets.UTF_8));
    }
}
