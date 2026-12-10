package com.jack.bytejudge.problem.validation.infrastructure.client;

/**
 * The judge could not be reached, answered with a non-2xx status, or answered with something that is
 * not the agreed contract. None of these is a verdict: the caller treats them as an execution that
 * produced no result, never as an empty or passing one.
 */
public final class JudgeExecutionException extends RuntimeException {

    /** Reported when the request produced no HTTP response at all (refused, timed out). */
    public static final int NO_HTTP_STATUS = -1;

    private final int httpStatus;

    public JudgeExecutionException(int httpStatus, String message, Throwable cause) {
        super(message, cause);
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }

    /** A 4xx answer: the judge refused the request itself, so the execution never started. */
    public boolean isClientRejection() {
        return httpStatus >= 400 && httpStatus < 500;
    }
}
