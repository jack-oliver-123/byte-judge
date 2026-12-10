package com.jack.bytejudge.judge.execution.domain;

import java.util.List;

/**
 * One validated execution request: the frozen program, the ordered test points and the limits.
 *
 * <p>{@code roundId}, {@code problemId}, {@code draftRevision} and {@code contentDigest} are carried
 * for correlation only. The judge never decides whether a result still applies — that three-way
 * comparison belongs to the problem service and runs against its own database.
 */
public record ExecutionRequest(String roundId, String problemId, long draftRevision,
                               String contentDigest, String language, String environmentId,
                               ResourceLimits limits, ProgramSource program,
                               List<ExecutionPoint> points) {

    public static final String JAVA_21 = "JAVA_21";

    public ExecutionRequest {
        points = points == null ? List.of() : List.copyOf(points);
    }
}
