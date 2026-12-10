package com.jack.bytejudge.judge.execution.interfaces.http.dto;

import com.jack.bytejudge.judge.execution.domain.CompileEvidence;
import com.jack.bytejudge.judge.execution.domain.ExecutionCaseVerdict;
import com.jack.bytejudge.judge.execution.domain.ExecutionOutcome;

import java.util.List;

/** Wire shape of a successful execution answer; it carries evidence, never source or output content. */
public record ExecutionResultDto(String roundId, String status, String executionFailureReason,
                                 CompileDto compile, List<CaseDto> cases) {

    public static ExecutionResultDto of(String roundId, ExecutionOutcome outcome) {
        return new ExecutionResultDto(roundId, outcome.status(), outcome.executionFailureReason(),
                CompileDto.of(outcome.compile()),
                outcome.cases().stream().map(CaseDto::of).toList());
    }

    public record CompileDto(String status, Integer exitStatus, Long cpuMs, Long wallMs,
                             Long memoryBytes, String diagnostic) {

        static CompileDto of(CompileEvidence evidence) {
            return evidence == null ? null : new CompileDto(evidence.status(), evidence.exitStatus(),
                    evidence.cpuMs(), evidence.wallMs(), evidence.memoryBytes(), evidence.diagnostic());
        }
    }

    public record CaseDto(int caseNo, String verdict, String evidenceSummary, String failureReason) {

        static CaseDto of(ExecutionCaseVerdict verdict) {
            return new CaseDto(verdict.caseNo(), verdict.verdict().name(), verdict.evidenceSummary(),
                    verdict.failureReason());
        }
    }
}
