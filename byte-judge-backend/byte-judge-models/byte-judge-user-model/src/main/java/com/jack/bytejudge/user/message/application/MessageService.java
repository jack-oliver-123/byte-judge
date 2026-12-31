package com.jack.bytejudge.user.message.application;

import com.jack.bytejudge.user.message.application.port.MessageRepository;
import com.jack.bytejudge.user.message.domain.ContestEvent;
import com.jack.bytejudge.user.message.domain.MessageNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MessageService {
    private final MessageRepository messages;

    public MessageService(MessageRepository messages) {
        this.messages = messages;
    }

    @Transactional
    public void deliver(long recipientId, ContestEvent event, long contestId, long revision) {
        if (!messages.recipientExists(recipientId)) {
            throw new MessageNotFoundException();
        }
        messages.deliver(recipientId, event, contestId, revision);
    }
}
