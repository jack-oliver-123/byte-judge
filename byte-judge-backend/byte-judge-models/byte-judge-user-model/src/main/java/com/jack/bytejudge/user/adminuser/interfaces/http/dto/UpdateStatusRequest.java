package com.jack.bytejudge.user.adminuser.interfaces.http.dto;

/** Status-only write body: no reason or other fields are accepted. */
public record UpdateStatusRequest(String status) {
}
