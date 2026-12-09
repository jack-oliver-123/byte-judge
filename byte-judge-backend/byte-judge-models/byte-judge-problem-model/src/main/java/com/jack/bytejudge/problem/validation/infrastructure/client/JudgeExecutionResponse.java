package com.jack.bytejudge.problem.validation.infrastructure.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * The {@code data} of a successful execution answer. Only the fields the problem service stores are
 * mapped; the compile evidence is diagnostic detail that stays on the judge side.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record JudgeExecutionResponse(String roundId, String status, String executionFailureReason,
                                     List<Case> cases) {

    /** {@code verdict} is the BR-04 name; an unknown name is a contract violation, not a verdict. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Case(int caseNo, String verdict, String evidenceSummary, String failureReason) {
    }
}
