package com.jack.bytejudge.submission.run.application.port;

/** Synchronous call to the judge's internal user-run contract. */
public interface JudgeRunClient {

    RunResult execute(RunRequest request);

    record RunRequest(long runId, String environmentId, int cpuTimeMs, int wallTimeMs,
                      int memoryMiB, String sourceBase64, String inputBase64) {
    }

    record RunResult(String status, String stdout, String stderr,
                     boolean stdoutTruncated, boolean stderrTruncated) {
    }
}
