package com.jack.bytejudge.submission.submission.application;

import com.jack.bytejudge.submission.submission.application.port.ExecutionMaterial;
import com.jack.bytejudge.submission.submission.application.port.JudgeSubmissionClient;
import com.jack.bytejudge.submission.submission.application.port.ProblemMaterialClient;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository;
import com.jack.bytejudge.submission.submission.domain.VersionConflictException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * FR-06/07/08: after a submission is durably accepted, verify the reading version against the
 * served frozen material, bind that trusted version, and run the material on the judge. The
 * terminal verdict and first round are written back before the caller sees a result.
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
    public boolean execute(long submissionId, long problemId, long readVersionId,
                           String language, String environmentId, String sourceCode) {
        if (submissions.hasRound(submissionId)) {
            return false; // idempotent replay: never judge the same accepted submission twice
        }
        ExecutionMaterial material = materials.fetch(problemId);
        if (material.versionId() != readVersionId || !material.language().equals(language)
                || !material.environmentId().equals(environmentId)) {
            throw new VersionConflictException();
        }
        if (!submissions.bindExecution(submissionId, material.versionId(), environmentId, null)) {
            throw new VersionConflictException();
        }
        JudgeSubmissionClient.Verdict verdict = judge.execute(submissionId, problemId, material,
                Base64.getEncoder().encodeToString(sourceCode.getBytes(StandardCharsets.UTF_8)));
        return submissions.complete(submissionId, verdict.verdict(), verdict.diagnostics());
    }
}
