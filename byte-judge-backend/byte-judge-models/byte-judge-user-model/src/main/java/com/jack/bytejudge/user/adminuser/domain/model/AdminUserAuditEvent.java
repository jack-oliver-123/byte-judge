package com.jack.bytejudge.user.adminuser.domain.model;

/** The only management events admitted by the V5 audit table check constraint. */
public enum AdminUserAuditEvent {
    DISABLE,
    ENABLE,
    PHONE_REVEAL
}
