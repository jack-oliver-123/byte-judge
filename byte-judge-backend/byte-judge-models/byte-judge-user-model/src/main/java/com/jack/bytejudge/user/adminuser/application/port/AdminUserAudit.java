package com.jack.bytejudge.user.adminuser.application.port;

import com.jack.bytejudge.user.adminuser.domain.model.AdminUserAuditEntry;

/** Append-only management audit sink. */
@FunctionalInterface
public interface AdminUserAudit {
    void record(AdminUserAuditEntry entry);
}
