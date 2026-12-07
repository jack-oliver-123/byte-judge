package com.jack.bytejudge.problem.validation.application.port;

import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;

import java.util.List;

/** The frozen snapshot handed to the executor; no live draft reference is included. */
public record ValidationExecution(long roundId, long problemId, long draftId, long draftRevision,
                                  String contentDigest, String language, String environmentId,
                                  DraftContent content, List<ArtifactManifest> artifacts) {
}
