package com.jack.bytejudge.user.adminuser.application.port;

import com.jack.bytejudge.user.account.domain.AccountStatus;
import com.jack.bytejudge.user.adminuser.application.UserSearchCriteria;
import com.jack.bytejudge.user.adminuser.domain.model.UserListItem;

import java.util.List;
import java.util.Optional;

/** Authoritative read/write access to ordinary user accounts within the management slice. */
public interface AdminUserRepository {

    long count(UserSearchCriteria criteria);

    List<UserListItem> findPage(UserSearchCriteria criteria);

    Optional<UserListItem> findVisible(long id);

    /** Present even when the account has no phone, so callers can still audit the reveal. */
    Optional<UserPhone> findPhone(long id);

    /** Locking read; concurrent status writers serialize on the target row. */
    StatusRow lockStatus(long id);

    /** Conditional write guarded by the status observed under the lock. */
    boolean changeStatus(long id, AccountStatus current, AccountStatus target);

    record UserPhone(String phone) { }

    record StatusRow(long id, AccountStatus status) { }
}
