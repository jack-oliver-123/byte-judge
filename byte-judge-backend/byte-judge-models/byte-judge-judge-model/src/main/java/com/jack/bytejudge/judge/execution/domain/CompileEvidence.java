package com.jack.bytejudge.judge.execution.domain;

/**
 * The raw evidence go-judge reported for one stage, reduced to the measurements the judge is
 * allowed to publish. {@code diagnostic} is a bounded, single-line excerpt used for compile failures;
 * it never contains source code, hidden data or a sandbox-internal path.
 */
public record CompileEvidence(String status, Integer exitStatus, Long cpuMs, Long wallMs,
                              Long memoryBytes, String diagnostic) {
}
