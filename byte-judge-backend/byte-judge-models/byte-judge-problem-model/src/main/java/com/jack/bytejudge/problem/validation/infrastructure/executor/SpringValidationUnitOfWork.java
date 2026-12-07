package com.jack.bytejudge.problem.validation.infrastructure.executor;

import com.jack.bytejudge.problem.validation.application.port.ValidationUnitOfWork;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/** REQUIRED transaction boundary; joins an enclosing draft write when invalidation is called. */
public final class SpringValidationUnitOfWork implements ValidationUnitOfWork {
    private final TransactionTemplate transactions;

    public SpringValidationUnitOfWork(PlatformTransactionManager transactions) {
        this.transactions = new TransactionTemplate(transactions);
    }

    @Override
    public <T> T execute(Supplier<T> work) {
        return transactions.execute(status -> work.get());
    }
}
