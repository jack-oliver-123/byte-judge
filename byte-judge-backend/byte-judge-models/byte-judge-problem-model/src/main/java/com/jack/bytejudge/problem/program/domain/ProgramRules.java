package com.jack.bytejudge.problem.program.domain;

import com.jack.bytejudge.problem.artifact.domain.ArtifactRules;

/**
 * Frozen program content rules. They are checked before the body is streamed, so an oversized
 * upload never reaches the protected volume, and they reuse the test-data rules wherever the rule
 * is genuinely the same one: the single-file bound and the display-name sanitisation.
 */
public final class ProgramRules {
    /** The same 1 MiB single-file bound as one test-data file (specification 002 D6). */
    public static final long MAX_BYTES = ArtifactRules.MAX_BYTES;

    private ProgramRules() {
    }

    public static void validateExpectedRevision(long expectedRevision) {
        if (expectedRevision < 0) {
            throw new InvalidProgramException("expectedRevision must not be negative.");
        }
    }

    /**
     * An empty file is not a program: unlike an input or an expected output, it cannot verify
     * anything. A negative size only means "unknown" and is rejected for the same reason.
     */
    public static void validateDeclaredSize(long declaredSize) {
        if (declaredSize < 0) {
            throw new InvalidProgramException("The declared program size is invalid.");
        }
        if (declaredSize == 0) {
            throw new InvalidProgramException("The validation program must not be empty.");
        }
        if (declaredSize > MAX_BYTES) {
            throw new ProgramTooLargeException(MAX_BYTES);
        }
    }

    /**
     * Display metadata only. The name never participates in path construction and the executor
     * decides the compiled file name from the frozen snapshot, so a sanitised name that does not
     * match the program's public type is a display concern, not a storage one.
     */
    public static String safeFileName(String original) {
        return ArtifactRules.safeFileName(original);
    }
}
