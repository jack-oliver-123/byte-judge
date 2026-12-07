package com.jack.bytejudge.problem.validation.domain.model;

import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;

/** One frozen test-data file and its verdict; verdict is null until execution writes back. */
public record ValidationCaseResult(long id, long roundId, int caseNo, ArtifactKind kind,
                                   int caseOrder, int displayOrder, String artifactDigest,
                                   ValidationVerdict verdict, String evidenceSummary,
                                   String failureReason) {
}
