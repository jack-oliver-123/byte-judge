package com.jack.bytejudge.problem.validation.domain.model;

import java.time.Instant;

/** A frozen validation run. Its revision/digest/environment triple is the publish gate. */
public record ValidationRound(long id, long problemId, long draftId, long draftRevision,
                              String contentDigest, String language, String environmentId,
                              int roundNo, ValidationStatus status, Instant startedAt,
                              Instant finishedAt, String resultSummary, String failureReason,
                              long createdById, Instant createdAt, long updatedById,
                              Instant updatedAt) {
}
