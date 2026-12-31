package com.jack.bytejudge.contest.contest.domain;

/** Explicit business rejection reason; controllers map it to a stable error code and message. */
public final class ContestRejectedException extends RuntimeException {
    public enum Reason {
        NOT_FOUND, NOT_PUBLISHED, REGISTRATION_CLOSED, WITHDRAWN, NOT_REGISTERED,
        PROBLEM_NOT_OPEN, INVALID_SUBMISSION, VERSION_CONFLICT, SCHEDULE_INVALID,
        FIXTURE_DISABLED, RESULT_UNAVAILABLE
    }

    private final Reason reason;

    public ContestRejectedException(Reason reason, String message) {
        super(message, null, false, false);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
