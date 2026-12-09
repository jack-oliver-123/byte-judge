package com.jack.bytejudge.problem.validation.infrastructure.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Where the judge service lives and how long one execution may take.
 *
 * <p>The read timeout covers a whole synchronous execution. With the BR-05 defaults (20 points, 5 s
 * wall clock each) the worst case is about 140 s; the 300 s default leaves room for the compile
 * stage and cleanup. A deployment that allows 30 s per point must raise it, because a timeout is
 * reported as a failed execution and the result is lost.
 *
 * <p>The credential is validated when the remote executor is assembled, not here: a deployment that
 * keeps the unavailable executor does not need one.
 */
@ConfigurationProperties("byte-judge.judge")
public record JudgeProperties(String serviceId, String caller, String credential,
                              Duration connectTimeout, Duration readTimeout) {

    public static final String DEFAULT_SERVICE_ID = "byte-judge-judge-model";
    /** The caller identity the judge service accepts on {@code X-Internal-Service}. */
    public static final String DEFAULT_CALLER = "problem";
    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(2);
    public static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(300);

    public JudgeProperties {
        serviceId = serviceId == null || serviceId.isBlank() ? DEFAULT_SERVICE_ID : serviceId;
        caller = caller == null || caller.isBlank() ? DEFAULT_CALLER : caller;
        connectTimeout = connectTimeout == null ? DEFAULT_CONNECT_TIMEOUT : connectTimeout;
        readTimeout = readTimeout == null ? DEFAULT_READ_TIMEOUT : readTimeout;
        if (connectTimeout.isZero() || connectTimeout.isNegative()) {
            throw new IllegalArgumentException("byte-judge.judge.connect-timeout must be positive");
        }
        if (readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("byte-judge.judge.read-timeout must be positive");
        }
    }
}
