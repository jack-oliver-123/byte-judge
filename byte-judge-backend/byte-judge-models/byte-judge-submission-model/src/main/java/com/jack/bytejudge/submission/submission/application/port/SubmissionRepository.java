package com.jack.bytejudge.submission.submission.application.port;

import java.util.List;
import java.util.Optional;

/** Ownership-scoped persistence. Every read/write is keyed by the authenticated userId. */
public interface SubmissionRepository {

    /** Returns the existing id when the exact payload was already accepted. */
    Optional<Long> findByRequestKey(long userId, String requestKey);

    /** Inserts a new submission; the (userId, requestKey) unique key is the final guard. */
    long insert(SubmissionRecord record);

    Optional<SubmissionRecord> findOwned(long userId, long submissionId);

    List<SubmissionRecord> findPage(long userId, long problemId, String verdict, long offset, int limit);

    long count(long userId, long problemId, String verdict);

    /** UserId-scoped aggregate facts for FR-10; no unbounded row scan in the service. */
    Aggregate aggregate(long userId);

    List<RoundRecord> findRounds(long userId, long submissionId);

    /** Inserts the first round and moves the submission to the judge's effective verdict. */
    boolean complete(long submissionId, String verdict, String diagnostics);

    boolean hasRound(long submissionId);

    record SubmissionRecord(long id, long userId, long problemId, long readVersionId,
                            String environmentId, String language, String sourceCode,
                            String requestKey, String payloadDigest, String scenario,
                            String status, String effectiveVerdict, String createdAt) {
    }

    record Aggregate(long submissions, long accepted, List<Long> passedProblemIds) {
    }

    record RoundRecord(long id, long submissionId, int roundNo, String status,
                       String verdict, String diagnostics) {
    }
}
