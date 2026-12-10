package com.jack.bytejudge.submission.submission.application;

import com.jack.bytejudge.submission.submission.application.port.ExecutionMaterial;
import com.jack.bytejudge.submission.submission.application.port.JudgeSubmissionClient;
import com.jack.bytejudge.submission.submission.application.port.ProblemMaterialClient;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * FR-06/07/08: after a submission is durably accepted, fetch the version's frozen material and run
 * it on the judge. The terminal verdict and first round are written back before the caller sees a
 * result, so C-side polling resolves without a second queueing subsystem in this slice.
 */
public class SubmissionExecutor {
    private final SubmissionRepository submissions;
    private final ProblemMaterialClient materials;
    private final JudgeSubmissionClient judge;

    public SubmissionExecutor(SubmissionRepository submissions, ProblemMaterialClient materials,
                              JudgeSubmissionClient judge) {
        this.submissions = submissions;
        this.materials = materials;
        this.judge = judge;
    }

    /** Returns true when this call produced the terminal write; false when one already exists. */
    public boolean execute(long submissionId, long problemId, String sourceCode) {
        if (submissions.hasRound(submissionId)) {
            return false; // idempotent replay: never judge the same accepted submission twice
        }
        ExecutionMaterial material = materials.fetch(problemId);
        JudgeSubmissionClient.Verdict verdict = judge.execute(submissionId, problemId, material,
                Base64.getEncoder().encodeToString(sourceCode.getBytes(StandardCharsets.UTF_8)));
        return submissions.complete(submissionId, verdict.verdict(), verdict.diagnostics());
    }
}
