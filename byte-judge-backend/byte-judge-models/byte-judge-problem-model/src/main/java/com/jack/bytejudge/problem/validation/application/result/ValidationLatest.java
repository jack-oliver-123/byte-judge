package com.jack.bytejudge.problem.validation.application.result;

import java.time.Instant;

/** Publish-gate projection. UNVERIFIED is a computed status, not a stored round state. */
public record ValidationLatest(long problemId, String status, Long roundId, Long draftRevision,
                               String contentDigest, String language, String environmentId,
                               Integer roundNo, Instant startedAt, Instant finishedAt,
                               String resultSummary, String failureReason) {

    public static ValidationLatest unverified(long problemId) {
        return new ValidationLatest(problemId, "UNVERIFIED", null, null, null, null, null, null,
                null, null, null, null);
    }
}
