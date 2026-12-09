package com.jack.bytejudge.user.adminuser.application.result;

import com.jack.bytejudge.user.adminuser.domain.model.UserListItem;

import java.util.List;

/** One stable page; total is computed with exactly the same conditions as the rows. */
public record UserPage(List<UserListItem> items, long total, int pageNum, int pageSize) {
}
