package com.jack.bytejudge.problem.validation.domain;

/** The expected revision is stale; carries the current revision and fingerprint for a rebase. */
public final class ValidationVersionConflictException extends RuntimeException {
    private final long currentRevision;
    private final String currentContentDigest;

    public ValidationVersionConflictException(long currentRevision, String currentContentDigest) {
        super("The draft revision changed concurrently.", null, false, false);
        this.currentRevision = currentRevision;
        this.currentContentDigest = currentContentDigest;
    }

    public long currentRevision() { return currentRevision; }

    public String currentContentDigest() { return currentContentDigest; }
}
