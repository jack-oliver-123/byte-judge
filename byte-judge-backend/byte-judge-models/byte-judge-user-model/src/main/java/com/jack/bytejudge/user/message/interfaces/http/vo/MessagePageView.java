package com.jack.bytejudge.user.message.interfaces.http.vo;

import com.jack.bytejudge.user.message.domain.MessageRecord;

import java.util.List;

public record MessagePageView(List<MessageView> items, long total, int pageNum, int pageSize) {
    public static MessagePageView from(List<MessageRecord> rows, long total, int pageNum, int pageSize) {
        return new MessagePageView(rows.stream().map(MessageView::from).toList(), total, pageNum, pageSize);
    }
}
