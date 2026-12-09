package com.jack.bytejudge.problem.publication.application.port;

import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;

import java.time.Instant;
import java.util.Optional;

/**
 * Persistence port for publication: the immutable version rows and the problem's publication
 * pointer. Both live in one aggregate because the pointer must move in the same statement set as
 * the version it points at — a served problem whose pointer is missing is exactly the state the
 * gate must never be able to observe.
 */
public interface ProblemVersionRepository {

    /** The version the problem is serving, resolved through {@code problem.currentVersionId}. */
    Optional<ProblemVersion> findCurrent(long problemId);

    /** The newest withdrawn version, used to answer an idempotent withdrawal. */
    Optional<ProblemVersion> findLatestWithdrawn(long problemId);

    /** Next per-problem version number; the caller holds the problem row lock. */
    int nextVersionNo(long problemId);

    long insert(NewProblemVersion version);

    /**
     * Moves the version row to {@code WITHDRAWN} and stamps who/when. Only a served row can be
     * withdrawn, so a concurrent second withdrawal changes nothing and returns false.
     */
    boolean markWithdrawn(long versionId, long operatorId, Instant at);

    /**
     * CAS on the problem row: publishes only a live {@code DRAFT} problem, sets {@code
     * everPublished} and points {@code currentVersionId} at the new version.
     */
    boolean attachPublishedVersion(long problemId, long versionId, Instant at);

    /**
     * CAS on the problem row: returns a {@code PUBLISHED} problem to {@code DRAFT} and clears the
     * pointer. The version row itself is kept.
     */
    boolean detachPublishedVersion(long problemId, long versionId, Instant at);

    /** Flat insert payload; {@code operatorId} becomes both the publisher and the audit actor. */
    record NewProblemVersion(long id, long problemId, int versionNo, long draftId,
                             long draftRevision, String contentDigest, String language,
                             String environmentId, long validationRoundId, long operatorId,
                             Instant publishedAt) {
    }
}
