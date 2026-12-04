package com.jack.bytejudge.problem.artifact.application.command;

/** Physical removal of one slot's manifest; the digest object on the volume is left in place. */
public record DeleteArtifactCommand(long problemId, long artifactId, long expectedRevision,
                                    long operatorId, String operatorAccount, String requestId) {
}
