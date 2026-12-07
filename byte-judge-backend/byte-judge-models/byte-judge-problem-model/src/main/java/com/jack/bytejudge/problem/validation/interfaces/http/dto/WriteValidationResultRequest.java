package com.jack.bytejudge.problem.validation.interfaces.http.dto;

import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.CaseVerdict;

import java.util.List;

/** Internal/test write-back body. The round snapshot, not this payload, decides validity. */
public record WriteValidationResultRequest(String language, String environmentId,
                                           String executionFailureReason, List<CaseVerdict> cases) {
}
