package com.jack.bytejudge.submission.submission.domain;

/** A client error in the submission contract, reported as INVALID_REQUEST. */
public final class InvalidSubmissionException extends RuntimeException {
    public InvalidSubmissionException(String message) {
        super(message);
    }
}
