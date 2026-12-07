package com.jack.bytejudge.problem.validation.application.port;

import java.util.function.Supplier;

/** Database write boundary; the executor is dispatched only after this transaction commits. */
public interface ValidationUnitOfWork {
    <T> T execute(Supplier<T> work);
}
