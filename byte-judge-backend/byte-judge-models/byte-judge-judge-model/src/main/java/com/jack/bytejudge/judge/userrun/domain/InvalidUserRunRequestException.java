package com.jack.bytejudge.judge.userrun.domain;

/** A malformed user-run request; reported as INVALID_REQUEST by the judge's error advice. */
public final class InvalidUserRunRequestException extends RuntimeException {
    public InvalidUserRunRequestException(String message) {
        super(message);
    }
}
