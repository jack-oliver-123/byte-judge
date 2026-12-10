package com.jack.bytejudge.judge.execution.domain;

import java.util.List;

/**
 * The result of one execution. {@code status} is {@code PASSED} only when every requested point ran
 * and every one of them was AC; anything else is {@code FAILED}.
 *
 * <p>{@code executionFailureReason} is set when the failure cannot be attributed to a single point
 * (compile failure, missing environment, unreadable data) and is then the only failure record.
 * {@code cases} contains only the points that actually ran, in execution order: BR-04 stops at the
 * first non-AC point and the remaining points are neither passed nor failed.
 */
public record ExecutionOutcome(String status, String executionFailureReason, CompileEvidence compile,
                               List<ExecutionCaseVerdict> cases) {

    public static final String PASSED = "PASSED";
    public static final String FAILED = "FAILED";

    /** Fixed markers; never carry a stack trace or an internal address. */
    public static final String COMPILE_ERROR = "CE";
    public static final String PLATFORM_ERROR = "SE";
    public static final String ENVIRONMENT_MISSING = "ENVIRONMENT_MISSING";

    public ExecutionOutcome {
        cases = cases == null ? List.of() : List.copyOf(cases);
    }

    public static ExecutionOutcome failed(String executionFailureReason, CompileEvidence compile) {
        return new ExecutionOutcome(FAILED, executionFailureReason, compile, List.of());
    }
}
