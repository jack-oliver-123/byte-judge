package com.jack.bytejudge.user.adminuser.domain;

/** A management request that cannot be accepted at the protocol boundary (HTTP 400). */
public final class InvalidUserManagementRequestException extends RuntimeException {
    public InvalidUserManagementRequestException(String message) {
        super(message, null, false, false);
    }
}
