package com.jack.bytejudge.problem.validation.domain;

/**
 * The draft holds no validation program for the requested language, so no round could verify its
 * test points. The start is rejected before a RUNNING round is created.
 */
public final class ValidationProgramMissingException extends RuntimeException {
    public ValidationProgramMissingException(String language) {
        super("No " + language + " validation program is registered for this draft.", null, false,
                false);
    }
}
