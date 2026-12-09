package com.jack.bytejudge.judge.execution.interfaces.http;

/** The caller did not present an accepted internal service identity; answered with 401 / 40100. */
public final class InternalCallRejectedException extends RuntimeException {

    public InternalCallRejectedException() {
        super("An internal service identity is required.");
    }
}
