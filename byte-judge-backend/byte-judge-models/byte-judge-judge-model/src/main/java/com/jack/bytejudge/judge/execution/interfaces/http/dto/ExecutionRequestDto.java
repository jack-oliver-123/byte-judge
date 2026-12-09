package com.jack.bytejudge.judge.execution.interfaces.http.dto;

import java.util.List;

/**
 * Wire shape of {@code POST /internal/v1/executions}. Boxed types keep "absent" distinguishable from
 * "zero" so a missing field is rejected instead of being read as a legitimate value.
 */
public record ExecutionRequestDto(String roundId, String problemId, Long draftRevision,
                                  String contentDigest, String language, String environmentId,
                                  LimitsDto limits, ProgramDto program, List<PointDto> points) {

    public record LimitsDto(Integer cpuTimeMs, Integer wallTimeMs, Integer memoryMiB) {
    }

    public record ProgramDto(String contentDigest, Long byteSize, String sourceBase64) {
    }

    public record PointDto(Integer pointNo, String family, Integer caseOrder, Integer inputCaseNo,
                           Integer expectedOutputCaseNo, String inputBase64,
                           String expectedOutputBase64) {
    }
}
