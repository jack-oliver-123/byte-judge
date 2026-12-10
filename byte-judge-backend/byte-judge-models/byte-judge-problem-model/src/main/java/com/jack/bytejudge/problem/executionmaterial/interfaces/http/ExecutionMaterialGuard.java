package com.jack.bytejudge.problem.executionmaterial.interfaces.http;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Dedicated internal identity for the submission service's execution-material reads. */
public final class ExecutionMaterialGuard {
    static final String CALLER_HEADER = "X-Internal-Service";
    static final String CREDENTIAL_HEADER = "X-Internal-Credential";

    private final String serviceName;
    private final byte[] credential;

    public ExecutionMaterialGuard(String serviceName, String credential) {
        if (serviceName == null || serviceName.isBlank()
                || credential == null || credential.length() < 32 || credential.contains("${")) {
            throw new IllegalStateException("The execution-material internal identity must be configured.");
        }
        this.serviceName = serviceName;
        this.credential = credential.getBytes(StandardCharsets.UTF_8);
    }

    public boolean accepts(HttpServletRequest request) {
        String supplied = request.getHeader(CREDENTIAL_HEADER);
        return serviceName.equals(request.getHeader(CALLER_HEADER)) && supplied != null
                && MessageDigest.isEqual(credential, supplied.getBytes(StandardCharsets.UTF_8));
    }
}
