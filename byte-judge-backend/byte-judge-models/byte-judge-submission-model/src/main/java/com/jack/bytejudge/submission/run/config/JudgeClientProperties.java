package com.jack.bytejudge.submission.run.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Judge connection for user runs. The credential has no default; a missing one fails startup. */
@ConfigurationProperties("byte-judge.judge")
public record JudgeClientProperties(String baseUrl, String serviceName, String credential,
                                    String environmentId, int cpuTimeMs, int wallTimeMs,
                                    int memoryMiB) {
    public static final String DEFAULT_SERVICE_NAME = "submission";
    private static final int MIN_CREDENTIAL_LENGTH = 32;

    public JudgeClientProperties {
        serviceName = serviceName == null || serviceName.isBlank()
                ? DEFAULT_SERVICE_NAME : serviceName;
        if (credential == null || credential.length() < MIN_CREDENTIAL_LENGTH
                || credential.contains("${")) {
            throw new IllegalStateException("byte-judge.judge.credential must be at least "
                    + MIN_CREDENTIAL_LENGTH + " characters and resolved by the deployment.");
        }
        if (baseUrl == null || baseUrl.isBlank() || environmentId == null || environmentId.isBlank()) {
            throw new IllegalStateException("byte-judge.judge.base-url and environment-id are required.");
        }
        cpuTimeMs = cpuTimeMs <= 0 ? 2000 : cpuTimeMs;
        wallTimeMs = wallTimeMs <= 0 ? 5000 : wallTimeMs;
        memoryMiB = memoryMiB <= 0 ? 256 : memoryMiB;
    }
}
