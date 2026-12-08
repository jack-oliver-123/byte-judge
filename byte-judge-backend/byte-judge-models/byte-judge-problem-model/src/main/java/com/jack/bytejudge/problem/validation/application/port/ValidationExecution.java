package com.jack.bytejudge.problem.validation.application.port;

import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;

import java.util.List;

/**
 * The frozen snapshot handed to the executor; no live draft reference is included. The program is
 * part of the snapshot because it is the input that verifies the frozen cases, and the digest on
 * the round already covers it.
 */
public record ValidationExecution(long roundId, long problemId, long draftId, long draftRevision,
                                  String contentDigest, String language, String environmentId,
                                  DraftContent content, List<ArtifactManifest> artifacts,
                                  List<DraftProgram> programs) {
    public ValidationExecution {
        artifacts = artifacts == null ? List.of() : List.copyOf(artifacts);
        programs = programs == null ? List.of() : List.copyOf(programs);
    }
}
