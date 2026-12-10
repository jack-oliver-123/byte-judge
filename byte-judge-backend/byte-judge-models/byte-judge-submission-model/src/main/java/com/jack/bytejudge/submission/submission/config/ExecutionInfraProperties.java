package com.jack.bytejudge.submission.submission.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Internal endpoints and credentials for formal submission execution. */
@ConfigurationProperties("byte-judge.execution")
public record ExecutionInfraProperties(String problemBaseUrl, String materialServiceName,
                                       String materialCredential, String judgeBaseUrl,
                                       String judgeServiceName, String judgeCredential) {
    private static final int MIN_CREDENTIAL_LENGTH = 32;

    public ExecutionInfraProperties {
        require(materialServiceName, "material-service-name");
        require(materialCredential, "material-credential");
        require(judgeServiceName, "judge-service-name");
        require(judgeCredential, "judge-credential");
        require(problemBaseUrl, "problem-base-url");
        require(judgeBaseUrl, "judge-base-url");
    }

    private static void require(String value, String name) {
        if (value == null || value.isBlank() || value.contains("${")
                || (name.endsWith("credential") && value.length() < MIN_CREDENTIAL_LENGTH)) {
            throw new IllegalStateException("byte-judge.execution." + name + " must be configured.");
        }
    }
}
