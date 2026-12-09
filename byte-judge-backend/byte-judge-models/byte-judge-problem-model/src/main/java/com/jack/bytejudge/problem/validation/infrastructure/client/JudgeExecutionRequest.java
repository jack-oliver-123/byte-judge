package com.jack.bytejudge.problem.validation.infrastructure.client;

import java.util.List;

/**
 * The wire shape of {@code POST /internal/v1/executions}; the contract lives in
 * {@code docs/backend/judge-execution-api.md}. Content travels base64-encoded because test data is
 * arbitrary bytes: JSON strings cannot carry them losslessly.
 *
 * <p>{@code roundId}, {@code draftRevision} and {@code contentDigest} are correlation fields. The
 * judge does not decide whether the result still applies — the problem service compares the frozen
 * round with its own database before it stores anything.
 */
public record JudgeExecutionRequest(String roundId, String problemId, long draftRevision,
                                    String contentDigest, String language, String environmentId,
                                    Limits limits, Program program, List<Point> points) {

    public record Limits(int cpuTimeMs, int wallTimeMs, int memoryMiB) {
    }

    public record Program(String contentDigest, long byteSize, String sourceBase64) {
    }

    public record Point(int pointNo, String family, int caseOrder, int inputCaseNo,
                        int expectedOutputCaseNo, String inputBase64, String expectedOutputBase64) {
    }
}
