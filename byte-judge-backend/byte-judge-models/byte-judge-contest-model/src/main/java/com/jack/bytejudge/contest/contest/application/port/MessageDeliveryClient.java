package com.jack.bytejudge.contest.contest.application.port;

/** Internal delivery to the user service's 008 contest-messages contract. */
public interface MessageDeliveryClient {
    boolean deliver(String eventType, long recipientId, long contestId, long objectRevision);
}
