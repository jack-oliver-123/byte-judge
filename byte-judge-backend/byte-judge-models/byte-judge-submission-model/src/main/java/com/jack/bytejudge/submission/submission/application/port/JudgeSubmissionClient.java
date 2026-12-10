package com.jack.bytejudge.submission.submission.application.port;

/** Executes one formal submission against the judge's frozen internal contract. */
public interface JudgeSubmissionClient {
    Verdict execute(long submissionId, long problemId, ExecutionMaterial material, String sourceBase64);

    /** Normalised verdict plus bounded diagnostics; failures are faults, not verdicts. */
    record Verdict(String status, String verdict, String diagnostics) {
        public boolean passed() {
            return "PASSED".equals(status);
        }
    }
}
