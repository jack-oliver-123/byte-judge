package com.jack.bytejudge.judge.execution.domain;

/**
 * The execution request cannot be accepted as sent: a required field is missing, a value is outside
 * its frozen range, a body cannot be decoded, or a declared digest/size does not match the bytes.
 * It is answered with HTTP 400 / {@code 40000} and never with a verdict.
 */
public final class InvalidExecutionRequestException extends RuntimeException {

    public InvalidExecutionRequestException(String message) {
        super(message);
    }
}
