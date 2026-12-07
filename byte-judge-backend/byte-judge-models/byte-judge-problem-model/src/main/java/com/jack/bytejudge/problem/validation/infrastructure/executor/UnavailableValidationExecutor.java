package com.jack.bytejudge.problem.validation.infrastructure.executor;

import com.jack.bytejudge.problem.validation.application.port.ValidationExecution;
import com.jack.bytejudge.problem.validation.application.port.ValidationExecutor;

/**
 * Production assembly has no execution implementation in this slice (spec 004 option A). Dispatch
 * fails loudly instead of leaving a RUNNING round that silently looks valid; only a test or a later
 * execution slice may supply a real executor.
 */
public final class UnavailableValidationExecutor implements ValidationExecutor {
    @Override
    public void dispatch(ValidationExecution execution) {
        throw new IllegalStateException(
                "No validation executor is configured; round " + execution.roundId()
                        + " remains RUNNING.");
    }
}
