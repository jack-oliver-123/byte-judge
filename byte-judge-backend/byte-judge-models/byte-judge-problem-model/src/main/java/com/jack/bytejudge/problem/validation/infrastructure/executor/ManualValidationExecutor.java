package com.jack.bytejudge.problem.validation.infrastructure.executor;

import com.jack.bytejudge.problem.validation.application.port.ValidationExecution;
import com.jack.bytejudge.problem.validation.application.port.ValidationExecutor;

/**
 * Test-harness executor: a start leaves the round RUNNING and the gated PUT result endpoint plays
 * the role of the executor write-back. Only assembled when the internal result endpoint is enabled;
 * production uses {@link UnavailableValidationExecutor} and fails loudly on dispatch.
 */
public final class ManualValidationExecutor implements ValidationExecutor {
    @Override
    public void dispatch(ValidationExecution execution) {
        // Intentionally does nothing; the test drives the write-back through the gated endpoint.
    }
}
