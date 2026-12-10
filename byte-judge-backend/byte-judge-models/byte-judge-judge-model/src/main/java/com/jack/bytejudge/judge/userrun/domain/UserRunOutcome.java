package com.jack.bytejudge.judge.userrun.domain;

/** Terminal RUN result. Output is already bounded to the C-side 16 KiB display limit. */
public record UserRunOutcome(String status, String stdout, String stderr,
                             boolean stdoutTruncated, boolean stderrTruncated) {

    public static final String RUN_COMPLETED = "RUN_COMPLETED";
    public static final String COMPILE_ERROR = "COMPILE_ERROR";
    public static final String RUNTIME_ERROR = "RUNTIME_ERROR";
    public static final String RESOURCE_LIMIT = "RESOURCE_LIMIT";
    public static final String SYSTEM_ERROR = "SYSTEM_ERROR";
}
