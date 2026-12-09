package com.jack.bytejudge.problem.audit.domain.model;

/**
 * Metadata only: request bodies, credentials and test data never belong in the audit trail.
 *
 * <p>The named factories are the supported construction path. They keep the event/outcome pair
 * out of positional argument lists, so a caller cannot silently record the wrong action by
 * swapping two neighbouring arguments.
 */
public record ProblemAuditEntry(ProblemAuditEvent event, ProblemAuditOutcome outcome,
                                Long operatorId, String operatorAccount, String reason,
                                Long problemId, String requestId) {

    public static ProblemAuditEntry problemCreated(long operatorId, String operatorAccount,
                                                   long problemId, String requestId) {
        return success(ProblemAuditEvent.PROBLEM_CREATE, operatorId, operatorAccount, null,
                problemId, requestId);
    }

    public static ProblemAuditEntry problemUpdated(long operatorId, String operatorAccount,
                                                   long problemId, String requestId) {
        return success(ProblemAuditEvent.PROBLEM_UPDATE, operatorId, operatorAccount, null,
                problemId, requestId);
    }

    public static ProblemAuditEntry problemDeleted(long operatorId, String operatorAccount,
                                                   long problemId, String requestId) {
        return success(ProblemAuditEvent.PROBLEM_DELETE, operatorId, operatorAccount, null,
                problemId, requestId);
    }

    public static ProblemAuditEntry adminPreview(long operatorId, String operatorAccount,
                                                 long problemId, String requestId) {
        return success(ProblemAuditEvent.ADMIN_ACCESS, operatorId, operatorAccount, "PREVIEW",
                problemId, requestId);
    }

    public static ProblemAuditEntry adminAccessDenied(long operatorId, String operatorAccount,
                                                      String reason, String requestId) {
        return new ProblemAuditEntry(ProblemAuditEvent.ADMIN_ACCESS, ProblemAuditOutcome.DENIED,
                operatorId, operatorAccount, reason, null, requestId);
    }

    public static ProblemAuditEntry adminAccessRejected(long operatorId, String operatorAccount,
                                                        String reason, String requestId) {
        return new ProblemAuditEntry(ProblemAuditEvent.ADMIN_ACCESS, ProblemAuditOutcome.REJECTED,
                operatorId, operatorAccount, reason, null, requestId);
    }

    public static ProblemAuditEntry artifactUploaded(long operatorId, String operatorAccount,
                                                     long problemId, String requestId) {
        return success(ProblemAuditEvent.ARTIFACT_UPLOAD, operatorId, operatorAccount, "REGISTERED",
                problemId, requestId);
    }

    public static ProblemAuditEntry artifactUploadRejected(long operatorId, String operatorAccount,
                                                           String reason, long problemId,
                                                           String requestId) {
        return new ProblemAuditEntry(ProblemAuditEvent.ARTIFACT_UPLOAD,
                ProblemAuditOutcome.REJECTED, operatorId, operatorAccount, reason, problemId,
                requestId);
    }

    public static ProblemAuditEntry artifactReplaced(long operatorId, String operatorAccount,
                                                     long problemId, String requestId) {
        return success(ProblemAuditEvent.ARTIFACT_REPLACE, operatorId, operatorAccount, "REPLACED",
                problemId, requestId);
    }

    public static ProblemAuditEntry artifactDeleted(long operatorId, String operatorAccount,
                                                    long problemId, String requestId) {
        return success(ProblemAuditEvent.ARTIFACT_DELETE, operatorId, operatorAccount, "DELETED",
                problemId, requestId);
    }

    public static ProblemAuditEntry artifactReordered(long operatorId, String operatorAccount,
                                                      long problemId, String requestId) {
        return success(ProblemAuditEvent.ARTIFACT_ORDER, operatorId, operatorAccount, "REORDERED",
                problemId, requestId);
    }

    /** Rejection of a replace, delete or reorder attempt, classified by the same reasons as upload. */
    public static ProblemAuditEntry artifactMaintenanceRejected(ProblemAuditEvent event,
                                                                long operatorId,
                                                                String operatorAccount,
                                                                String reason, long problemId,
                                                                String requestId) {
        return new ProblemAuditEntry(event, ProblemAuditOutcome.REJECTED, operatorId,
                operatorAccount, reason, problemId, requestId);
    }

    public static ProblemAuditEntry programUploaded(long operatorId, String operatorAccount,
                                                    long problemId, String requestId) {
        return success(ProblemAuditEvent.PROGRAM_UPLOAD, operatorId, operatorAccount, "REGISTERED",
                problemId, requestId);
    }

    public static ProblemAuditEntry programReplaced(long operatorId, String operatorAccount,
                                                    long problemId, String requestId) {
        return success(ProblemAuditEvent.PROGRAM_REPLACE, operatorId, operatorAccount, "REPLACED",
                problemId, requestId);
    }

    public static ProblemAuditEntry programDeleted(long operatorId, String operatorAccount,
                                                   long problemId, String requestId) {
        return success(ProblemAuditEvent.PROGRAM_DELETE, operatorId, operatorAccount, "DELETED",
                problemId, requestId);
    }

    /** Rejection of an upload, replacement or deletion attempt, classified by the same reasons. */
    public static ProblemAuditEntry programChangeRejected(ProblemAuditEvent event, long operatorId,
                                                          String operatorAccount, String reason,
                                                          long problemId, String requestId) {
        return new ProblemAuditEntry(event, ProblemAuditOutcome.REJECTED, operatorId,
                operatorAccount, reason, problemId, requestId);
    }

    public static ProblemAuditEntry validationStarted(long operatorId, String operatorAccount,
                                                      long problemId, String requestId) {
        return success(ProblemAuditEvent.VALIDATION_START, operatorId, operatorAccount, "STARTED",
                problemId, requestId);
    }

    public static ProblemAuditEntry validationStartRejected(long operatorId, String operatorAccount,
                                                            String reason, long problemId,
                                                            String requestId) {
        return new ProblemAuditEntry(ProblemAuditEvent.VALIDATION_START,
                ProblemAuditOutcome.REJECTED, operatorId, operatorAccount, reason, problemId,
                requestId);
    }

    public static ProblemAuditEntry validationPassed(long operatorId, String operatorAccount,
                                                     long problemId, String requestId) {
        return success(ProblemAuditEvent.VALIDATION_PASS, operatorId, operatorAccount, "PASSED",
                problemId, requestId);
    }

    public static ProblemAuditEntry validationFailed(long operatorId, String operatorAccount,
                                                     String reason, long problemId,
                                                     String requestId) {
        return new ProblemAuditEntry(ProblemAuditEvent.VALIDATION_FAIL,
                ProblemAuditOutcome.SUCCESS, operatorId, operatorAccount, reason, problemId,
                requestId);
    }

    public static ProblemAuditEntry validationInvalidated(long operatorId, String operatorAccount,
                                                          String reason, long problemId,
                                                          String requestId) {
        return success(ProblemAuditEvent.VALIDATION_INVALIDATE, operatorId, operatorAccount, reason,
                problemId, requestId);
    }

    public static ProblemAuditEntry validationResultRejected(long operatorId, String operatorAccount,
                                                             String reason, long problemId,
                                                             String requestId) {
        return new ProblemAuditEntry(ProblemAuditEvent.VALIDATION_RESULT_REJECTED,
                ProblemAuditOutcome.REJECTED, operatorId, operatorAccount, reason, problemId,
                requestId);
    }

    /** A draft passed the publish gate and an immutable version was created. */
    public static ProblemAuditEntry problemPublished(long operatorId, String operatorAccount,
                                                     String reason, long problemId,
                                                     String requestId) {
        return success(ProblemAuditEvent.PROBLEM_PUBLISH, operatorId, operatorAccount, reason,
                problemId, requestId);
    }

    /** The publish gate refused the request; {@code reason} is the failing clause. */
    public static ProblemAuditEntry problemPublishRejected(long operatorId, String operatorAccount,
                                                           String reason, long problemId,
                                                           String requestId) {
        return new ProblemAuditEntry(ProblemAuditEvent.PROBLEM_PUBLISH,
                ProblemAuditOutcome.REJECTED, operatorId, operatorAccount, reason, problemId,
                requestId);
    }

    /** The served version was withdrawn; the version row and its history are kept. */
    public static ProblemAuditEntry problemWithdrawn(long operatorId, String operatorAccount,
                                                     long problemId, String requestId) {
        return success(ProblemAuditEvent.PROBLEM_WITHDRAW, operatorId, operatorAccount, "WITHDRAWN",
                problemId, requestId);
    }

    /** Withdrawal was refused, for example because nothing is being served. */
    public static ProblemAuditEntry problemWithdrawRejected(long operatorId, String operatorAccount,
                                                            String reason, long problemId,
                                                            String requestId) {
        return new ProblemAuditEntry(ProblemAuditEvent.PROBLEM_WITHDRAW,
                ProblemAuditOutcome.REJECTED, operatorId, operatorAccount, reason, problemId,
                requestId);
    }

    private static ProblemAuditEntry success(ProblemAuditEvent event, long operatorId,
                                             String operatorAccount, String reason,
                                             long problemId, String requestId) {
        return new ProblemAuditEntry(event, ProblemAuditOutcome.SUCCESS, operatorId,
                operatorAccount, reason, problemId, requestId);
    }
}
