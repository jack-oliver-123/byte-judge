package com.jack.bytejudge.problem.publication.domain.model;

import java.time.Instant;

/**
 * One publication event: the frozen identity of a draft that passed the publish gate (spec 004 D5)
 * plus who published it and when. The content binding — {@code draftRevision}, {@code
 * contentDigest}, {@code language}, {@code environmentId} and the proving {@code
 * validationRoundId} — never changes; withdrawal only moves {@code status} and the withdrawal
 * columns, which is what keeps 下架 from deleting history.
 */
public record ProblemVersion(long id, long problemId, int versionNo, long draftId,
                             long draftRevision, String contentDigest, String language,
                             String environmentId, long validationRoundId,
                             ProblemVersionStatus status, long publishedById, Instant publishedAt,
                             Long withdrawnById, Instant withdrawnAt) {

    public boolean isServed() {
        return status == ProblemVersionStatus.PUBLISHED;
    }
}
