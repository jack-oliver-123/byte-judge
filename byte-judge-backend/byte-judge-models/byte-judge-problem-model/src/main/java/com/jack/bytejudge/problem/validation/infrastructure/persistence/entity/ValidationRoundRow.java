package com.jack.bytejudge.problem.validation.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence projection of problem_validation_round. */
public record ValidationRoundRow(long id, long problemId, long draftId, long draftRevision,
                                 String contentDigest, String language, String environmentId,
                                 int roundNo, String status, LocalDateTime startedAt,
                                 LocalDateTime finishedAt, String resultSummary,
                                 String failureReason, long createdById, LocalDateTime createdAt,
                                 long updatedById, LocalDateTime updatedAt) {
}
