package com.jack.bytejudge.user.adminuser.interfaces.http.dto;

import com.jack.bytejudge.user.adminuser.application.command.SearchUsersCommand;

/** Wire shape of the search body; parsed by the strict management JSON reader. */
public record SearchUsersRequest(String id, String phone, String nickname, String accountKeyword,
                                 String status, Integer pageNum, Integer pageSize) {

    public SearchUsersCommand toCommand() {
        return new SearchUsersCommand(id, phone, nickname, accountKeyword, status, pageNum, pageSize);
    }
}
