package com.jack.bytejudge.problem.validation.application.port;

import com.jack.bytejudge.problem.validation.application.command.WriteValidationResultCommand;

/**
 * The write-back seam an executor uses to record its result. It is the same entry point the internal
 * {@code PUT .../result} endpoint uses, so a real executor and a manual one cannot diverge: both go
 * through the state machine and its three-way revision/digest/language-environment comparison.
 */
public interface ValidationResultWriter {

    void writeResult(WriteValidationResultCommand command);
}
