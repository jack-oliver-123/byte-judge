package com.jack.bytejudge.user.adminuser.application.command;

/** Raw protocol values before validation and normalization; null means "not provided". */
public record SearchUsersCommand(String id, String phone, String nickname, String accountKeyword,
                                 String status, Integer pageNum, Integer pageSize) {
}
