package com.jack.bytejudge.problem.audit.domain.model;

/** Every management fact the problem service records, regardless of which feature produced it. */
public enum ProblemAuditEvent {
    PROBLEM_CREATE, PROBLEM_UPDATE, PROBLEM_DELETE, ADMIN_ACCESS, ARTIFACT_UPLOAD,
    ARTIFACT_REPLACE, ARTIFACT_DELETE, ARTIFACT_ORDER,
    VALIDATION_START, VALIDATION_PASS, VALIDATION_FAIL, VALIDATION_INVALIDATE,
    VALIDATION_RESULT_REJECTED, PROGRAM_UPLOAD, PROGRAM_REPLACE, PROGRAM_DELETE
}
