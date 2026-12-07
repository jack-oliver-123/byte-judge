package com.jack.bytejudge.problem.validation.application.port;

/**
 * Single entry point every draft write path calls after a successful revision advance.
 *
 * <p>Only content fields, resource limits and the test-data manifest exist on problem_draft today.
 * If enable-language or environment columns are added later, their write paths MUST call this
 * method in the same transaction; otherwise a PASSED round could survive an environment change.
 */
public interface DraftValidationInvalidator {
    void invalidateDraft(long problemId, long draftId, long operatorId, String operatorAccount,
                         String requestId, String reason);
}
