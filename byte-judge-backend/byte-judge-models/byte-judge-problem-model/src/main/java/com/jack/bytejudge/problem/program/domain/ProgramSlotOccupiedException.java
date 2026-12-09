package com.jack.bytejudge.problem.program.domain;

/**
 * The draft already holds a program for the requested language. An upload never replaces silently:
 * a replacement advances the draft revision and invalidates the previous validation against the
 * old program, so the caller must ask for it explicitly.
 */
public final class ProgramSlotOccupiedException extends RuntimeException {
    public ProgramSlotOccupiedException() {
        super("The validation program slot is already occupied.", null, false, false);
    }
}
