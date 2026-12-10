package com.jack.bytejudge.judge.userrun.domain;

import com.jack.bytejudge.judge.execution.domain.ResourceLimits;

/**
 * One user RUN: a program, one custom input and the fixed language environment. It never carries
 * expected output, sample data or hidden data, so the verdict can only say RUN_COMPLETED/CE/RE/
 * RESOURCE_LIMIT/SE — never AC or WA.
 */
public record UserRunRequest(String runId, String environmentId, ResourceLimits limits,
                             byte[] source, byte[] input) {
    public UserRunRequest {
        if (runId == null || !runId.matches("[0-9]{1,19}")) {
            throw new InvalidUserRunRequestException("runId must be a decimal identifier.");
        }
        if (source == null) {
            throw new InvalidUserRunRequestException("A program is required.");
        }
        if (input == null) {
            throw new InvalidUserRunRequestException("Custom input is required (may be empty).");
        }
    }
}
