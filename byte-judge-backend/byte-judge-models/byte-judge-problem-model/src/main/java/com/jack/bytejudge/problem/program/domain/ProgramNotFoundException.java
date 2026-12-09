package com.jack.bytejudge.problem.program.domain;

/**
 * The draft holds no program for the requested language, so there is nothing to replace or delete.
 * Reported as {@code NOT_FOUND}; the language is the caller's, never echoed from storage.
 */
public final class ProgramNotFoundException extends RuntimeException {
    public ProgramNotFoundException() {
        super("The validation program was not found.", null, false, false);
    }
}
