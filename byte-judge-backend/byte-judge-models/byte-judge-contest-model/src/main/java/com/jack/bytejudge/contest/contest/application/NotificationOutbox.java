package com.jack.bytejudge.contest.contest.application;

import com.jack.bytejudge.contest.contest.application.port.ContestRepository;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository.OutboxRow;
import com.jack.bytejudge.contest.contest.application.port.MessageDeliveryClient;

import java.time.Instant;

/**
 * Durable notification delivery. Events are enqueued in the same transaction as the business fact
 * and retried with backoff. The unique (recipientId,eventType,contestId,objectRevision) key plus
 * the user service's delete tombstone make duplicate delivery idempotent and non-resurrecting.
 */
public class NotificationOutbox {
    static final int MAX_ATTEMPTS = 8;

    private final ContestRepository repository;
    private final MessageDeliveryClient delivery;

    public NotificationOutbox(ContestRepository repository, MessageDeliveryClient delivery) {
        this.repository = repository;
        this.delivery = delivery;
    }

    public void enqueue(String eventType, long recipientId, long contestId, long objectRevision) {
        Instant now = repository.now();
        repository.insertOutbox(new OutboxRow(repository.nextId(), eventType, recipientId,
                contestId, objectRevision, "PENDING", 0, now, now, null, null));
    }

    /** Called after each business transition; temporary failures stay retryable. */
    public int deliverPending() {
        int sent = 0;
        for (OutboxRow row : repository.findPendingOutbox(repository.now(), 50)) {
            boolean ok;
            try {
                ok = delivery.deliver(row.eventType(), row.recipientId(), row.contestId(),
                        row.objectRevision());
            } catch (RuntimeException failure) {
                ok = false;
            }
            Instant now = repository.now();
            if (ok) {
                repository.markOutboxSent(row.id(), now);
                sent++;
            } else {
                int attempts = row.attempts() + 1;
                long delaySeconds = Math.min(300L, 2L << Math.min(attempts - 1, 7));
                String status = attempts >= MAX_ATTEMPTS ? "FAILED" : "PENDING";
                repository.markOutboxFailed(row.id(), status, now.plusSeconds(delaySeconds));
            }
        }
        return sent;
    }
}
