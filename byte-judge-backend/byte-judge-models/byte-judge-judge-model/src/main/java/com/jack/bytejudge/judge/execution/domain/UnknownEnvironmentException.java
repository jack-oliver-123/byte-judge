package com.jack.bytejudge.judge.execution.domain;

/**
 * The request names an {@code environmentId} that is not registered on this judge. There is no
 * default environment and no nearest match: running a different environment and reporting it under
 * the requested identifier would make the frozen content digest a lie.
 */
public final class UnknownEnvironmentException extends RuntimeException {

    private final String environmentId;

    public UnknownEnvironmentException(String environmentId) {
        super("The requested language environment is not available on this judge.");
        this.environmentId = environmentId;
    }

    /** The identifier the caller asked for; logged, never echoed into a verdict. */
    public String environmentId() {
        return environmentId;
    }
}
