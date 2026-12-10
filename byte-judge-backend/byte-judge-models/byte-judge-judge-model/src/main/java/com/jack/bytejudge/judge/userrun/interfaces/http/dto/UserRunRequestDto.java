package com.jack.bytejudge.judge.userrun.interfaces.http.dto;

/** Wire shape of POST /internal/v1/user-runs. No expected output or hidden data is accepted. */
public record UserRunRequestDto(String runId, String environmentId, LimitsDto limits,
                                String sourceBase64, String inputBase64) {
    public record LimitsDto(Integer cpuTimeMs, Integer wallTimeMs, Integer memoryMiB) { }
}
