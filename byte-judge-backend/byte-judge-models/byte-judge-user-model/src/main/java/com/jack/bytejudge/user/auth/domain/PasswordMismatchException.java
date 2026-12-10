package com.jack.bytejudge.user.auth.domain;

/** The old password did not match; no account or session state has been changed. */
public final class PasswordMismatchException extends RuntimeException {
    public PasswordMismatchException() {
        super("Old password does not match.", null, false, false);
    }
}
