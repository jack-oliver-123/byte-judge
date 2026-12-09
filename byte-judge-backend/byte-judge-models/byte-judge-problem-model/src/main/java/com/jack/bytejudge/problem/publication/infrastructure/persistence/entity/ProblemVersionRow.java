package com.jack.bytejudge.problem.publication.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/**
 * Read-side version projection; the adapter converts {@code status} and {@code snapshotState} back
 * to their domain enums. {@code snapshotState} is nullable in the record only so a row read by a
 * statement that predates V9 folds to {@code UNRECOVERABLE} instead of inventing readability.
 */
public record ProblemVersionRow(long id, long problemId, int versionNo, long draftId,
                                long draftRevision, String contentDigest, String language,
                                String environmentId, long validationRoundId, String status,
                                String snapshotState, long publishedById,
                                LocalDateTime publishedAt, Long withdrawnById,
                                LocalDateTime withdrawnAt) {
}
