package com.jack.bytejudge.judge.execution.domain;

/**
 * The eight BR-04 verdicts. {@code SE} is the platform-error verdict; it is never a user-program
 * outcome, so a sandbox failure or a missing environment must be reported as {@code SE} rather than
 * being folded into {@code CE} or {@code RE}.
 */
public enum ExecutionVerdict {
    AC,
    WA,
    CE,
    TLE,
    MLE,
    OLE,
    RE,
    SE
}
