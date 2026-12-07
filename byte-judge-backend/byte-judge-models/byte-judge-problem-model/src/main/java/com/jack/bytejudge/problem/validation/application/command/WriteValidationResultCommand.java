package com.jack.bytejudge.problem.validation.application.command;

import com.jack.bytejudge.problem.admin.application.AdminActor;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.CaseVerdict;

import java.util.List;

/** Executor write-back; version fields come from the frozen round, never from the caller. */
public record WriteValidationResultCommand(long problemId, long roundId, String language,
                                           String environmentId, String executionFailureReason,
                                           List<CaseVerdict> cases, AdminActor actor,
                                           String requestId) {
}
