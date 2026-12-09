package com.jack.bytejudge.problem.publication.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Read-side version projection; the adapter converts {@code status} back to the domain enum. */
public record ProblemVersionRow(long id, long problemId, int versionNo, long draftId,
                                long draftRevision, String contentDigest, String language,
                                String environmentId, long validationRoundId, String status,
                                long publishedById, LocalDateTime publishedAt, Long withdrawnById,
                                LocalDateTime withdrawnAt) {
}
