package com.jack.bytejudge.user.adminuser.application;

import com.jack.bytejudge.user.account.domain.AccountStatus;
import com.jack.bytejudge.user.adminuser.application.command.SearchUsersCommand;
import com.jack.bytejudge.user.adminuser.domain.InvalidUserManagementRequestException;
import com.jack.bytejudge.user.adminuser.domain.PhoneRules;

import java.util.Set;

/**
 * Validated, normalized search conditions. Blank inputs become absent filters and never reach SQL;
 * every retained value is bound as a parameter and non-empty conditions are combined with AND.
 */
public record UserSearchCriteria(Long id, String phoneDigits, String nicknamePattern,
                                 String accountPattern, AccountStatus status,
                                 int pageNum, int pageSize) {

    public static final int DEFAULT_PAGE_NUM = 1;
    public static final int DEFAULT_PAGE_SIZE = 20;
    private static final Set<Integer> ALLOWED_PAGE_SIZES = Set.of(10, 20, 50);

    public static UserSearchCriteria from(SearchUsersCommand command) {
        Long id = parseId(command.id());
        String phoneDigits = PhoneRules.digits(PhoneRules.normalize(command.phone()));
        String nickname = UserLikePattern.contains(command.nickname(), false);
        String account = UserLikePattern.contains(command.accountKeyword(), true);
        AccountStatus status = StatusInput.optional(command.status());
        int pageNum = command.pageNum() == null ? DEFAULT_PAGE_NUM : command.pageNum();
        int pageSize = command.pageSize() == null ? DEFAULT_PAGE_SIZE : command.pageSize();
        if (pageNum < 1 || !ALLOWED_PAGE_SIZES.contains(pageSize)) {
            throw new InvalidUserManagementRequestException("Invalid pagination parameters.");
        }
        return new UserSearchCriteria(id, phoneDigits, nickname, account, status, pageNum, pageSize);
    }

    public long offset() {
        return ((long) pageNum - 1) * pageSize;
    }

    private static Long parseId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.strip();
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) < '0' || value.charAt(index) > '9') {
                throw new InvalidUserManagementRequestException("Invalid user id.");
            }
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException invalid) {
            throw new InvalidUserManagementRequestException("Invalid user id.");
        }
    }

}
