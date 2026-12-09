package com.jack.bytejudge.problem.publication.domain.model;

import java.time.Instant;

/**
 * One publication event: the frozen identity of a draft that passed the publish gate (spec 004 D5)
 * plus who published it and when. The content binding — {@code draftRevision}, {@code
 * contentDigest}, {@code language}, {@code environmentId} and the proving {@code
 * validationRoundId} — never changes; withdrawal only moves {@code status} and the withdrawal
 * columns, which is what keeps 下架 from deleting history.
 *
 * <p>{@code snapshotState} says whether the material behind that binding is still present. It is
 * part of the version because readability is a property of the version row itself: a caller
 * holding a {@link ProblemVersion} must be able to tell "readable" from "published before V9"
 * without guessing from a missing snapshot.
 */
public record ProblemVersion(long id, long problemId, int versionNo, long draftId,
                             long draftRevision, String contentDigest, String language,
                             String environmentId, long validationRoundId,
                             SnapshotState snapshotState,
                             ProblemVersionStatus status, long publishedById, Instant publishedAt,
                             Long withdrawnById, Instant withdrawnAt) {

    public ProblemVersion {
        if (snapshotState == null) {
            // A row written before V9 added the column has no state; it cannot be served.
            snapshotState = SnapshotState.UNRECOVERABLE;
        }
    }

    public boolean isServed() {
        return status == ProblemVersionStatus.PUBLISHED;
    }

    /** Whether the version's own content can still be read back and served. */
    public boolean isContentReadable() {
        return snapshotState == SnapshotState.CAPTURED;
    }
}