package com.jack.bytejudge.user.auth.domain;

import java.time.Duration;

/** Registration is temporarily denied after the account or source dimension reached its failure threshold. */
public final class RegisterRateLimitedException extends RuntimeException {
    private final Duration retryAfter;

    public RegisterRateLimitedException(Duration retryAfter) {
        super("Too many registration attempts; retry later.");
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
