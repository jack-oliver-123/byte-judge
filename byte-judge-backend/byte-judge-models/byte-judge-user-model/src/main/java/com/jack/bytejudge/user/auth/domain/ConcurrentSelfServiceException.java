package com.jack.bytejudge.user.auth.domain;

/** A concurrent self-service write already advanced the account; retry from fresh state. */
public final class ConcurrentSelfServiceException extends RuntimeException {
    public ConcurrentSelfServiceException() {
        super("Account changed concurrently.", null, false, false);
    }
}
