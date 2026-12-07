package com.jack.bytejudge.problem.validation.infrastructure.persistence.entity;

/** Persistence projection of problem_validation_case_result. */
public record ValidationCaseResultRow(long id, long roundId, int caseNo, String kind,
                                      int caseOrder, int displayOrder, String artifactDigest,
                                      String verdict, String evidenceSummary,
                                      String failureReason) {
}
