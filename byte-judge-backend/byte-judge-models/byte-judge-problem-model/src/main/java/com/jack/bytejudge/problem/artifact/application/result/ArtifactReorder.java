package com.jack.bytejudge.problem.artifact.application.result;

import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;

import java.util.List;

/** Receipt for a committed display-order change: the draft's manifests in their new order. */
public record ArtifactReorder(List<ArtifactManifest> artifacts, long revision) {
}
