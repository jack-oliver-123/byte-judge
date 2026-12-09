package com.jack.bytejudge.problem.validation.application.port;

import com.jack.bytejudge.problem.admin.application.AdminActor;
import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;

import java.util.List;

/**
 * The frozen snapshot handed to the executor; no live draft reference is included. The program is
 * part of the snapshot because it is the input that verifies the frozen cases, and the digest on
 * the round already covers it.
 *
 * <p>{@code cases} carries the frozen case rows exactly as they were written: the executor reports a
 * verdict per {@code caseNo}, so it must not re-derive the numbering from {@code artifacts} with its
 * own ordering and risk reporting against the wrong row.
 */
public record ValidationExecution(long roundId, long problemId, long draftId, long draftRevision,
                                  String contentDigest, String language, String environmentId,
                                  DraftContent content, List<ArtifactManifest> artifacts,
                                  List<DraftProgram> programs, List<FrozenCase> cases,
                                  AdminActor actor, String requestId) {
    public ValidationExecution {
        artifacts = artifacts == null ? List.of() : List.copyOf(artifacts);
        programs = programs == null ? List.of() : List.copyOf(programs);
        cases = cases == null ? List.of() : List.copyOf(cases);
    }

    /** One frozen test-data row; {@code caseNo} is the number the write-back addresses. */
    public record FrozenCase(int caseNo, ArtifactKind kind, int caseOrder, int displayOrder,
                             String artifactDigest) {
    }
}
