package com.jack.bytejudge.submission.submission.domain;

/** The client's reading version does not match the version whose frozen material is served. */
public class VersionConflictException extends RuntimeException {
    public VersionConflictException() {
        super("The submitted version is no longer served.", null, false, false);
    }
}
