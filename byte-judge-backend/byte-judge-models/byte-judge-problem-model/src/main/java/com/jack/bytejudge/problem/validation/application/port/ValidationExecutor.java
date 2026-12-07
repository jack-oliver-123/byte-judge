package com.jack.bytejudge.problem.validation.application.port;

/** Execution port. Production has no implementation in this slice; see ValidationConfiguration. */
public interface ValidationExecutor {
    void dispatch(ValidationExecution execution);
}
