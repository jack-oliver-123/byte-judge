package com.jack.bytejudge.user.adminuser.domain.model;

/**
 * Metadata-only audit fact. {@code reason} is the operator-supplied purpose of a phone reveal;
 * the phone number itself is never allowed into the audit trail.
 */
public record AdminUserAuditEntry(AdminUserAuditEvent event, AdminUserAuditOutcome outcome,
                                  long operatorId, String operatorAccount, long targetId,
                                  String reason, String requestId) {

    public static AdminUserAuditEntry statusChanged(boolean disabling, long operatorId,
                                                    String operatorAccount, long targetId,
                                                    String requestId) {
        return new AdminUserAuditEntry(disabling ? AdminUserAuditEvent.DISABLE
                        : AdminUserAuditEvent.ENABLE, AdminUserAuditOutcome.SUCCESS, operatorId,
                operatorAccount, targetId, null, requestId);
    }

    public static AdminUserAuditEntry phoneRevealed(long operatorId, String operatorAccount,
                                                    long targetId, String reason, String requestId) {
        return new AdminUserAuditEntry(AdminUserAuditEvent.PHONE_REVEAL, AdminUserAuditOutcome.SUCCESS,
                operatorId, operatorAccount, targetId, reason, requestId);
    }
}
