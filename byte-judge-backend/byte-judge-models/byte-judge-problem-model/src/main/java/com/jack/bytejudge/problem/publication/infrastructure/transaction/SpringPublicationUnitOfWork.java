package com.jack.bytejudge.problem.publication.infrastructure.transaction;

import com.jack.bytejudge.problem.publication.application.port.PublicationUnitOfWork;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/** REQUIRED transaction boundary: the gate's reads and the version insert share one transaction. */
public final class SpringPublicationUnitOfWork implements PublicationUnitOfWork {
    private final TransactionTemplate transactions;

    public SpringPublicationUnitOfWork(PlatformTransactionManager transactions) {
        this.transactions = new TransactionTemplate(transactions);
    }

    @Override
    public <T> T execute(Supplier<T> work) {
        return transactions.execute(status -> work.get());
    }
}
