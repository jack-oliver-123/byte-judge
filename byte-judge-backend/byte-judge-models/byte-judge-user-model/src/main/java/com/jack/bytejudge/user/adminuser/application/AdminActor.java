package com.jack.bytejudge.user.adminuser.application;

/** The verified session principal and correlation id of one management request. */
public record AdminActor(long userId, String account, String requestId) {
}
