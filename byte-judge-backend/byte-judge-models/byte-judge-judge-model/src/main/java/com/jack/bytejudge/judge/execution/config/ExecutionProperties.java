package com.jack.bytejudge.judge.execution.config;

import com.jack.bytejudge.judge.execution.domain.JudgeEnvironment;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Configuration of the execution endpoint.
 *
 * <p>The internal credential is required and must be a real, high-entropy value: an unset placeholder
 * or a short string fails the service at startup instead of letting it accept calls it cannot
 * authenticate. The environment list must not be empty for the same reason — a judge that can run
 * nothing must not start and answer SE to every round.
 *
 * @param internalServiceName the caller identity accepted on {@code X-Internal-Service}
 * @param internalCredential the credential that caller must present (at least 32 characters)
 * @param maxRequestBytes the bound on one execution request body
 * @param environments the immutable language environments this judge can actually run
 */
@ConfigurationProperties("byte-judge.execution")
public record ExecutionProperties(String internalServiceName, String internalCredential,
                                  long maxRequestBytes, List<JudgeEnvironment> environments) {

    public static final String DEFAULT_INTERNAL_SERVICE_NAME = "problem";
    public static final long DEFAULT_MAX_REQUEST_BYTES = 64L * 1024L * 1024L;
    private static final int MIN_CREDENTIAL_LENGTH = 32;

    public ExecutionProperties {
        internalServiceName = internalServiceName == null || internalServiceName.isBlank()
                ? DEFAULT_INTERNAL_SERVICE_NAME : internalServiceName;
        if (internalCredential == null || internalCredential.length() < MIN_CREDENTIAL_LENGTH
                || internalCredential.contains("${")) {
            throw new IllegalStateException(
                    "byte-judge.execution.internal-credential must be at least "
                            + MIN_CREDENTIAL_LENGTH + " characters and resolved by the deployment.");
        }
        maxRequestBytes = maxRequestBytes <= 0 ? DEFAULT_MAX_REQUEST_BYTES : maxRequestBytes;
        if (environments == null || environments.isEmpty()) {
            throw new IllegalStateException(
                    "byte-judge.execution.environments must define at least one runnable environment.");
        }
        environments = List.copyOf(environments);
    }
}
