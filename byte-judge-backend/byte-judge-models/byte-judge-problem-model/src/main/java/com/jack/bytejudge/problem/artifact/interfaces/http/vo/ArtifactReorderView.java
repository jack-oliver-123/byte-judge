package com.jack.bytejudge.problem.artifact.interfaces.http.vo;

import com.jack.bytejudge.problem.admin.interfaces.http.vo.ArtifactManifestView;
import com.jack.bytejudge.problem.artifact.application.result.ArtifactReorder;

import java.util.List;

/** Receipt for a display-order change: the manifests in their new order plus the new revision. */
public record ArtifactReorderView(List<ArtifactManifestView> artifacts, long revision) {

    public static ArtifactReorderView of(ArtifactReorder reorder) {
        return new ArtifactReorderView(
                reorder.artifacts().stream().map(ArtifactManifestView::from).toList(),
                reorder.revision());
    }
}
