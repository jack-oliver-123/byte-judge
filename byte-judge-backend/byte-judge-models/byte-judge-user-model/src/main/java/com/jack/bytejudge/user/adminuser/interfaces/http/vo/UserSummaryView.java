package com.jack.bytejudge.user.adminuser.interfaces.http.vo;

import com.jack.bytejudge.user.adminuser.domain.model.UserListItem;

import java.time.Instant;
import java.time.format.DateTimeFormatter;

/** The only list/detail shape; it never contains a full phone or a role. */
public record UserSummaryView(String id, String account, String nickname, String phoneMasked,
                              String status, String createdAt, String updatedAt) {

    public static UserSummaryView from(UserListItem item) {
        return new UserSummaryView(Long.toString(item.id()), item.account(), item.nickname(),
                item.phoneMasked(), item.status().name(), utc(item.createdAt()), utc(item.updatedAt()));
    }

    static String utc(Instant value) {
        return value == null ? null : DateTimeFormatter.ISO_INSTANT.format(value);
    }
}
