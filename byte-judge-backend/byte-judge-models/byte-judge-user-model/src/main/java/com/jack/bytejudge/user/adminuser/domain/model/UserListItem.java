package com.jack.bytejudge.user.adminuser.domain.model;

import com.jack.bytejudge.user.account.domain.AccountStatus;

import java.time.Instant;

/**
 * Safe management projection: it carries the masked phone only. The full phone never crosses the
 * persistence boundary into this record.
 */
public record UserListItem(long id, String account, String nickname, String phoneMasked,
                           AccountStatus status, Instant createdAt, Instant updatedAt) {
}
