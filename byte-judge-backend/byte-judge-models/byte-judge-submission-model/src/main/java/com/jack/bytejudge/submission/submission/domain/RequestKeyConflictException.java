package com.jack.bytejudge.submission.submission.domain;

/** A requestKey was already used with a different payload. */
public final class RequestKeyConflictException extends RuntimeException {
    public RequestKeyConflictException() {
        super("Request key already used with a different payload.", null, false, false);
    }
}
