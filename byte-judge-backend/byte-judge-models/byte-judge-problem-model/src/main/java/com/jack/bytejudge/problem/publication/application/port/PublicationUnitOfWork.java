package com.jack.bytejudge.problem.publication.application.port;

import java.util.function.Supplier;

/**
 * Transaction boundary for one publication decision. The gate and the version insert must be one
 * unit: the proof is read and consumed inside the same transaction that moves the pointer, so a
 * validation result written back concurrently cannot slip between the comparison and the publish.
 */
public interface PublicationUnitOfWork {
    <T> T execute(Supplier<T> work);
}
