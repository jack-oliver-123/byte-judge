package com.jack.bytejudge.problem.artifact.application.result;

/** Receipt for a committed deletion: the slot is free again and the draft gains a revision. */
public record ArtifactDeletion(long artifactId, long revision) {
}
