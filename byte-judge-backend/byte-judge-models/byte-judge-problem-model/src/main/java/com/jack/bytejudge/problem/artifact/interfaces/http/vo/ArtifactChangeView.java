package com.jack.bytejudge.problem.artifact.interfaces.http.vo;

import com.jack.bytejudge.problem.artifact.application.result.ArtifactChange;

/** Receipt for a replacement; the manifest keeps its slot and the draft revision is echoed. */
public record ArtifactChangeView(String artifactId, String contentDigest, long byteSize,
                                 String fileName, String kind, int caseOrder, int displayOrder,
                                 long revision) {

    public static ArtifactChangeView of(ArtifactChange change) {
        return new ArtifactChangeView(Long.toString(change.artifactId()), change.contentDigest(),
                change.byteSize(), change.fileName(), change.kind().name(), change.caseOrder(),
                change.displayOrder(), change.revision());
    }
}
