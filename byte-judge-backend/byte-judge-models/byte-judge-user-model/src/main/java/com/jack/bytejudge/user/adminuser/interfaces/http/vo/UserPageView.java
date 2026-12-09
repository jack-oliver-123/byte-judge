package com.jack.bytejudge.user.adminuser.interfaces.http.vo;

import com.jack.bytejudge.user.adminuser.application.result.UserPage;

import java.util.List;

/** Stable page envelope: total is computed with the same filters as the rows. */
public record UserPageView(List<UserSummaryView> items, long total, int pageNum, int pageSize) {
    public static UserPageView from(UserPage page) {
        return new UserPageView(page.items().stream().map(UserSummaryView::from).toList(),
                page.total(), page.pageNum(), page.pageSize());
    }
}
