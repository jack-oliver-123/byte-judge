package com.jack.bytejudge.submission.submission.domain;

/** No authenticated session reached a protected submission route. */
public final class SubmissionAuthenticationException extends RuntimeException {
    public SubmissionAuthenticationException() {
        super("Authentication required.", null, false, false);
    }
}
