package com.jack.bytejudge.problem.validation.domain;

/** The round does not exist or does not belong to the requested problem. */
public final class ValidationRoundNotFoundException extends RuntimeException {
    public ValidationRoundNotFoundException() {
        super("Validation round was not found.", null, false, false);
    }
}
