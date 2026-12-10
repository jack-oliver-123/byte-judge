package com.jack.bytejudge.submission.run.application.port;

import java.util.Optional;

/** Independent RUN records, scoped to the session user and expiring from the same table. */
public interface RunRepository {

    long insert(RunRecord record);

    Optional<RunRecord> findByRequestKey(long userId, String requestKey);

    Optional<RunRecord> findOwned(long userId, long runId);

    /** Writes the judge's terminal result; conditional on WAITING so retries cannot overwrite it. */
    boolean complete(long runId, String verdict, String stdout, String stderr,
                     boolean stdoutTruncated, boolean stderrTruncated);

    record RunRecord(long id, long userId, long problemId, String sourceCode, String customInput,
                     String requestKey, String payloadDigest, String status, String verdict,
                     String stdout, String stderr, boolean stdoutTruncated, boolean stderrTruncated,
                     String createdAt) {
    }
}
