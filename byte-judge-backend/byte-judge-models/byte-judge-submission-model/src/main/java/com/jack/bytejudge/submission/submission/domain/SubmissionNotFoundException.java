package com.jack.bytejudge.submission.submission.domain;

/** Missing or not owned by the session user; clients cannot tell the two apart. */
public final class SubmissionNotFoundException extends RuntimeException {
    public SubmissionNotFoundException() {
        super("Submission not found.", null, false, false);
    }
}
