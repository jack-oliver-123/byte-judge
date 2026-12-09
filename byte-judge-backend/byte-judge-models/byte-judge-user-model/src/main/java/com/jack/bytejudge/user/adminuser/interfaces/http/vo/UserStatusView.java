package com.jack.bytejudge.user.adminuser.interfaces.http.vo;

import com.jack.bytejudge.user.adminuser.application.result.UserStatus;

/** Idempotent status receipt, identical whether or not the state actually changed. */
public record UserStatusView(String id, String status) {
    public static UserStatusView from(UserStatus status) {
        return new UserStatusView(Long.toString(status.id()), status.status().name());
    }
}
