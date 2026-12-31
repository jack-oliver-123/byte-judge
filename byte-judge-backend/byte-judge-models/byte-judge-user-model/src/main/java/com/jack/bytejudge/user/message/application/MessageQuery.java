package com.jack.bytejudge.user.message.application;

import com.jack.bytejudge.user.message.application.port.MessageRepository;
import com.jack.bytejudge.user.message.domain.MessageRecord;
import com.jack.bytejudge.user.message.domain.MessageNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class MessageQuery {
    private final MessageRepository messages;

    public MessageQuery(MessageRepository messages) {
        this.messages = messages;
    }

    @Transactional(readOnly = true)
    public List<MessageRecord> page(long recipientId, String status, int pageNum, int pageSize) {
        return messages.page(recipientId, status, pageNum, pageSize);
    }

    @Transactional(readOnly = true)
    public long count(long recipientId, String status) {
        return messages.count(recipientId, status);
    }

    @Transactional(readOnly = true)
    public long unreadCount(long recipientId) {
        return messages.count(recipientId, "UNREAD");
    }

    @Transactional(readOnly = true)
    public MessageRecord detail(long recipientId, long id) {
        return messages.find(recipientId, id);
    }

    @Transactional
    public MessageRecord markRead(long recipientId, long id) {
        messages.markRead(recipientId, id);
        return messages.find(recipientId, id);
    }

    @Transactional
    public void delete(long recipientId, long id) {
        messages.delete(recipientId, id);
    }
}
