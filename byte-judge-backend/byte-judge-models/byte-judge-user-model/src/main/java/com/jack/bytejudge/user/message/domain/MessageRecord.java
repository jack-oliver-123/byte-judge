package com.jack.bytejudge.user.message.domain;

import com.jack.bytejudge.user.message.infrastructure.persistence.mapper.MessageMapper;

public record MessageRecord(long id, long recipientId, String eventType, long contestId,
                            String title, String summary, String createdAt, String readAt,
                            String targetPath) {
    public static MessageRecord from(MessageMapper.MessageRow row) {
        if (row == null) {
            throw new MessageNotFoundException();
        }
        return new MessageRecord(row.id(), row.recipientId(), row.eventType(), row.contestId(),
                row.title(), row.summary(), row.createdAt(), row.readAt(), row.targetPath());
    }
}
