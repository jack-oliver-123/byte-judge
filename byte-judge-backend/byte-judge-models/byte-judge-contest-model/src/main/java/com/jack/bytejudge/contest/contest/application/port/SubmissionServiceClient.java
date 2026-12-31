package com.jack.bytejudge.contest.contest.application.port;

import java.time.Instant;
import java.util.List;

/** Trusted internal contract with the submission service; never exposed to the browser. */
public interface SubmissionServiceClient {

    AcceptResult acceptContestSubmission(ContestSubmissionCommand command);

    long acceptContestRun(long userId, long contestId, long problemId, String sourceCode,
                          String customInput, String requestKey, String environmentId);

    AuthoritativeSnapshot snapshot(long contestId);

    boolean rejudge(long contestId, long submissionId, String verdict);

    record ContestSubmissionCommand(long contestId, long userId, long problemId, long versionId,
                                    int position, String language, String environmentId, String sourceCode,
                                    String requestKey, String scenario, Instant startAt, Instant endAt) { }

    record AcceptResult(long submissionId, Instant acceptedAt, long verifiedVersionId) { }

    record AuthoritativeSnapshot(long contestId, Instant serverTime, long admissionRevision,
                                 long resultRevision, int activeCount, List<OfficialRow> submissions) { }

    record OfficialRow(long submissionId, long userId, long problemId, long versionId,
                       Instant acceptedAt, String scenario, String status, String effectiveVerdict,
                       long resultRevision) { }
}
