package com.jack.bytejudge.problem.program.domain;

/** The streamed program exceeded the single-file bound. Reported as {@code PAYLOAD_TOO_LARGE}. */
public final class ProgramTooLargeException extends InvalidProgramException {
    public ProgramTooLargeException(long limit) {
        super("The validation program exceeds the " + limit + " byte limit.");
    }
}
