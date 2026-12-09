package com.jack.bytejudge.user.adminuser.application.result;

import com.jack.bytejudge.user.account.domain.AccountStatus;

/** Idempotent status receipt; identical for a real change and an already-satisfied request. */
public record UserStatus(long id, AccountStatus status) {
}
