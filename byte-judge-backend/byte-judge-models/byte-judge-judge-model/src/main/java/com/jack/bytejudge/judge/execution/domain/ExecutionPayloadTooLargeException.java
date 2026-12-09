package com.jack.bytejudge.judge.execution.domain;

/** The request body or one decoded field exceeds the configured bound; answered with 413 / 41300. */
public final class ExecutionPayloadTooLargeException extends RuntimeException {

    public ExecutionPayloadTooLargeException(String message) {
        super(message);
    }
}
