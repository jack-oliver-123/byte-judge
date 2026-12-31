package com.jack.bytejudge.submission.contest.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Authoritative contest submission facts; no browser identity is ever passed into these methods. */
public interface ContestSubmissionRepository {

    Instant serverTime();

    Optional<ContestSubmissionRow> findByRequestKey(long userId, String requestKey);

    long insert(ContestSubmissionRow row);

    boolean complete(long submissionId, String verdict, String diagnostics);

    boolean reviseOfficial(long contestId, long submissionId, String verdict);

    List<ContestSubmissionRow> findOfficial(long contestId);

    int countActiveOfficial(long contestId);

    long sumResultRevision(long contestId);

    record ContestSubmissionRow(long id, long userId, long problemId, long readVersionId,
                                String environmentId, String language, String sourceCode,
                                String requestKey, String payloadDigest, String scenario,
                                long contestId, long verifiedVersionId, String verifiedEnvironmentId,
                                String status, String effectiveVerdict, long resultRevision,
                                Instant createdAt) { }
}
