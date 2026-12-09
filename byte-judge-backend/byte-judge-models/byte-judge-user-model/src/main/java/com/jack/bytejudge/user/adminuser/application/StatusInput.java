package com.jack.bytejudge.user.adminuser.application;

import com.jack.bytejudge.user.account.domain.AccountStatus;
import com.jack.bytejudge.user.adminuser.domain.InvalidUserManagementRequestException;

import java.util.Locale;

/** The one place where a protocol status string becomes a stored account status. */
public final class StatusInput {
    private StatusInput() { }

    public static AccountStatus parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidUserManagementRequestException("Status is required.");
        }
        try {
            return AccountStatus.valueOf(raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new InvalidUserManagementRequestException("Invalid account status.");
        }
    }

    public static AccountStatus optional(String raw) {
        return raw == null || raw.isBlank() ? null : parse(raw);
    }
}
