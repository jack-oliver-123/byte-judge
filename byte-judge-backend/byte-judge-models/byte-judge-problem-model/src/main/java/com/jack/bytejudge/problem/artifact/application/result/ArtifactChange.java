package com.jack.bytejudge.problem.artifact.application.result;

import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;

/** Receipt for a committed replacement: the manifest keeps its slot, the draft gains a revision. */
public record ArtifactChange(long artifactId, String contentDigest, long byteSize, String fileName,
                             ArtifactKind kind, int caseOrder, int displayOrder, long revision) {
}
