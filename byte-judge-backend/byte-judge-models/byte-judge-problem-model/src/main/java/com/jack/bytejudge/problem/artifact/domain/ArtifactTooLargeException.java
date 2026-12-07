package com.jack.bytejudge.problem.artifact.domain;

/** The streamed content exceeded the per-file bound. Reported as {@code PAYLOAD_TOO_LARGE}. */
public final class ArtifactTooLargeException extends InvalidArtifactException {
    public ArtifactTooLargeException(long limit) {
        super("Artifact exceeds the " + limit + " byte limit.");
    }
}
