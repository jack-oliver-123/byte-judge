package com.jack.bytejudge.problem.artifact.interfaces.http.vo;

import com.jack.bytejudge.problem.artifact.application.result.ArtifactDeletion;

/** Receipt for a deletion: the slot is free and the draft revision is echoed. */
public record ArtifactDeletionView(String artifactId, long revision) {

    public static ArtifactDeletionView of(ArtifactDeletion deletion) {
        return new ArtifactDeletionView(Long.toString(deletion.artifactId()), deletion.revision());
    }
}
