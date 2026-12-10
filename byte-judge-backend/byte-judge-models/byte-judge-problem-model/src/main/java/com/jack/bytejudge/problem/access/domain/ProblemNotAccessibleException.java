package com.jack.bytejudge.problem.access.domain;

/** Uniform "missing or not accessible" response for public problem reads. */
public final class ProblemNotAccessibleException extends RuntimeException {
    public ProblemNotAccessibleException() {
        super("Problem not accessible.", null, false, false);
    }
}
