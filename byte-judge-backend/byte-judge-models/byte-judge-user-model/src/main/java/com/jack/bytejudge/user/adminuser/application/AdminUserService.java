package com.jack.bytejudge.user.adminuser.application;

import com.jack.bytejudge.user.account.domain.AccountStatus;
import com.jack.bytejudge.user.adminuser.application.port.AdminUserAudit;
import com.jack.bytejudge.user.adminuser.application.port.AdminUserRepository;
import com.jack.bytejudge.user.adminuser.application.result.PhoneReveal;
import com.jack.bytejudge.user.adminuser.application.result.UserPage;
import com.jack.bytejudge.user.adminuser.application.result.UserStatus;
import com.jack.bytejudge.user.adminuser.domain.UserNotFoundException;
import com.jack.bytejudge.user.adminuser.domain.UserProfileRules;
import com.jack.bytejudge.user.adminuser.domain.model.AdminUserAuditEntry;
import com.jack.bytejudge.user.adminuser.domain.model.UserListItem;
import com.jack.bytejudge.user.auth.application.port.AuthAudit;
import com.jack.bytejudge.user.auth.domain.model.AuthAuditEntry;
import com.jack.bytejudge.user.auth.domain.model.AuthEvent;
import com.jack.bytejudge.user.auth.domain.model.AuthOutcome;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Ordinary-user management use cases. Status changes and their audit facts share one transaction,
 * and the locking read makes a repeated concurrent request observe the already-applied state
 * instead of producing a second write or audit row.
 */
public class AdminUserService {
    private static final String PHONE_SEARCH_REASON = "USER_PHONE_SEARCH";

    private final AdminUserRepository users;
    private final AdminUserAudit audit;
    private final AuthAudit accessAudit;

    public AdminUserService(AdminUserRepository users, AdminUserAudit audit, AuthAudit accessAudit) {
        this.users = users;
        this.audit = audit;
        this.accessAudit = accessAudit;
    }

    @Transactional
    public UserPage search(UserSearchCriteria criteria, AdminActor actor) {
        long total = users.count(criteria);
        List<UserListItem> items = total == 0 ? List.of() : users.findPage(criteria);
        // An exact full-phone query is a sensitive lookup. Record only a fixed classification and
        // the correlation id; neither the query value nor any phone text enters the audit row.
        if (criteria.phoneDigits() != null) {
            accessAudit.record(new AuthAuditEntry(AuthEvent.ADMIN_ACCESS, AuthOutcome.SUCCESS,
                    actor.userId(), actor.account(), PHONE_SEARCH_REASON, actor.requestId()));
        }
        return new UserPage(items, total, criteria.pageNum(), criteria.pageSize());
    }

    @Transactional(readOnly = true)
    public UserListItem detail(long id) {
        return users.findVisible(id).orElseThrow(UserNotFoundException::new);
    }

    @Transactional
    public PhoneReveal revealPhone(long id, String rawReason, AdminActor actor) {
        String reason = UserProfileRules.requireReason(rawReason);
        AdminUserRepository.UserPhone target = users.findPhone(id)
                .orElseThrow(UserNotFoundException::new);
        // The audit is committed with the response: a failed audit write yields no phone result.
        audit.record(AdminUserAuditEntry.phoneRevealed(actor.userId(), actor.account(), id, reason,
                actor.requestId()));
        return new PhoneReveal(id, target.phone());
    }

    @Transactional
    public UserStatus changeStatus(long id, String rawStatus, AdminActor actor) {
        return changeStatus(id, StatusInput.parse(rawStatus), actor);
    }

    @Transactional
    public UserStatus changeStatus(long id, AccountStatus target, AdminActor actor) {
        AdminUserRepository.StatusRow current = users.lockStatus(id);
        if (current == null) {
            throw new UserNotFoundException();
        }
        if (current.status() == target) {
            // Idempotent receipt: no write, no audit, no authentication epoch change.
            return new UserStatus(id, target);
        }
        if (!users.changeStatus(id, current.status(), target)) {
            throw new IllegalStateException("Status update lost its row lock.");
        }
        audit.record(AdminUserAuditEntry.statusChanged(target == AccountStatus.DISABLED,
                actor.userId(), actor.account(), id, actor.requestId()));
        return new UserStatus(id, target);
    }
}
