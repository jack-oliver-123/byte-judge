package com.jack.bytejudge.user.message.interfaces.http.vo;

import com.jack.bytejudge.user.message.domain.MessageRecord;

public record MessageView(String id, String contestId, String eventType, String title, String summary,
                          String createdAt, String readAt, String targetPath) {
    public static MessageView from(MessageRecord row) {
        return new MessageView(Long.toString(row.id()), Long.toString(row.contestId()), row.eventType(),
                row.title(), row.summary(), row.createdAt(), row.readAt(), row.targetPath());
    }
}
