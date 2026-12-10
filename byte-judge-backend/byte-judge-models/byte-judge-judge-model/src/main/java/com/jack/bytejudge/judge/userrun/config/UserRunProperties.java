package com.jack.bytejudge.judge.userrun.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Dedicated credential for the submission service's user-run calls. It has no default: a deployment
 * that forgets it fails at startup rather than accepting unauthenticated execution requests.
 */
@ConfigurationProperties("byte-judge.user-run")
public record UserRunProperties(String serviceName, String credential) {
    public static final String DEFAULT_SERVICE_NAME = "submission";
    private static final int MIN_CREDENTIAL_LENGTH = 32;

    public UserRunProperties {
        serviceName = serviceName == null || serviceName.isBlank()
                ? DEFAULT_SERVICE_NAME : serviceName;
        if (credential == null || credential.length() < MIN_CREDENTIAL_LENGTH
                || credential.contains("${")) {
            throw new IllegalStateException("byte-judge.user-run.credential must be at least "
                    + MIN_CREDENTIAL_LENGTH + " characters and resolved by the deployment.");
        }
    }
}
