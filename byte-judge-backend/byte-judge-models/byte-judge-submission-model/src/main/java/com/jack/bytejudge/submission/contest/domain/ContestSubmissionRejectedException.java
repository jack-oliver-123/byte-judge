package com.jack.bytejudge.submission.contest.domain;

/** Explicit rejection reason for trusted contest admission (asserted by callers and tests). */
public final class ContestSubmissionRejectedException extends RuntimeException {
    private final String reason;

    public ContestSubmissionRejectedException(String reason, String message) {
        super(message, null, false, false);
        this.reason = reason;
    }

    public String reason() {
        return reason;
    }
}
