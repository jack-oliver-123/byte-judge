package com.jack.bytejudge.user.message.application.port;

import com.jack.bytejudge.user.message.domain.ContestEvent;
import com.jack.bytejudge.user.message.domain.MessageRecord;

import java.util.List;

public interface MessageRepository {
    boolean recipientExists(long recipientId);

    void deliver(long recipientId, ContestEvent event, long contestId, long revision);

    MessageRecord find(long recipientId, long id);

    long count(long recipientId, String status);

    List<MessageRecord> page(long recipientId, String status, int pageNum, int pageSize);

    void markRead(long recipientId, long id);

    void delete(long recipientId, long id);
}
