package com.jack.bytejudge.user.adminuser.application;

import com.jack.bytejudge.user.account.domain.AccountRole;
import com.jack.bytejudge.user.account.domain.AccountStatus;
import com.jack.bytejudge.user.adminuser.application.port.AdminUserAudit;
import com.jack.bytejudge.user.adminuser.application.port.AdminUserRepository;
import com.jack.bytejudge.user.adminuser.application.result.PhoneReveal;
import com.jack.bytejudge.user.adminuser.application.result.UserPage;
import com.jack.bytejudge.user.adminuser.application.result.UserStatus;
import com.jack.bytejudge.user.adminuser.domain.InvalidUserManagementRequestException;
import com.jack.bytejudge.user.adminuser.domain.UserNotFoundException;
import com.jack.bytejudge.user.adminuser.domain.model.AdminUserAuditEntry;
import com.jack.bytejudge.user.adminuser.domain.model.AdminUserAuditEvent;
import com.jack.bytejudge.user.adminuser.domain.model.UserListItem;
import com.jack.bytejudge.user.auth.application.port.AuthAudit;
import com.jack.bytejudge.user.auth.domain.model.AuthAuditEntry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminUserServiceTest {
    private static final AdminActor ACTOR = new AdminActor(9L, "admin_one", "request-1");

    @Test
    void alreadySatisfiedStatusIsAnIdempotentReceiptWithoutSideEffects() {
        FakeRepository repository = new FakeRepository();
        repository.add(1L, AccountStatus.NORMAL, 7L, null);
        List<AdminUserAuditEntry> audits = new ArrayList<>();
        AdminUserService service = new AdminUserService(repository, audits::add, entry -> { });

        UserStatus result = service.changeStatus(1L, "NORMAL", ACTOR);

        assertThat(result.status()).isEqualTo(AccountStatus.NORMAL);
        assertThat(repository.updates).isZero();
        assertThat(repository.users.get(1L).authEpoch()).isEqualTo(7L);
        assertThat(audits).isEmpty();
    }

    @Test
    void realDisableUpdatesOnceAdvancesEpochOnceAndWritesOneAudit() {
        FakeRepository repository = new FakeRepository();
        repository.add(1L, AccountStatus.NORMAL, 7L, null);
        List<AdminUserAuditEntry> audits = new ArrayList<>();
        AdminUserService service = new AdminUserService(repository, audits::add, entry -> { });

        assertThat(service.changeStatus(1L, "DISABLED", ACTOR).status()).isEqualTo(AccountStatus.DISABLED);
        assertThat(repository.updates).isEqualTo(1);
        assertThat(repository.users.get(1L).authEpoch()).isEqualTo(8L);
        assertThat(audits).hasSize(1);
        assertThat(audits.get(0).event()).isEqualTo(AdminUserAuditEvent.DISABLE);
        assertThat(audits.get(0).operatorId()).isEqualTo(9L);
        assertThat(audits.get(0).targetId()).isEqualTo(1L);
        assertThat(audits.get(0).reason()).isNull();
        assertThat(audits.get(0).requestId()).isEqualTo("request-1");

        // A repeated concurrent request observes the already-applied state.
        assertThat(service.changeStatus(1L, "DISABLED", ACTOR).status()).isEqualTo(AccountStatus.DISABLED);
        assertThat(repository.updates).isEqualTo(1);
        assertThat(repository.users.get(1L).authEpoch()).isEqualTo(8L);
        assertThat(audits).hasSize(1);
    }

    @Test
    void restoreWritesAnEnableAuditWithoutRollingBackTheEpoch() {
        FakeRepository repository = new FakeRepository();
        repository.add(1L, AccountStatus.DISABLED, 8L, null);
        List<AdminUserAuditEntry> audits = new ArrayList<>();
        AdminUserService service = new AdminUserService(repository, audits::add, entry -> { });

        assertThat(service.changeStatus(1L, "NORMAL", ACTOR).status()).isEqualTo(AccountStatus.NORMAL);
        assertThat(repository.users.get(1L).authEpoch()).isEqualTo(8L);
        assertThat(repository.updates).isEqualTo(1);
        assertThat(audits).extracting(AdminUserAuditEntry::event)
                .containsExactly(AdminUserAuditEvent.ENABLE);
    }

    @Test
    void missingAndAdministratorTargetsAreIndistinguishableAndNeverAudited() {
        FakeRepository repository = new FakeRepository();
        repository.add(2L, AccountStatus.NORMAL, 0L, null);
        repository.users.get(2L).role = AccountRole.ADMIN;
        List<AdminUserAuditEntry> audits = new ArrayList<>();
        AdminUserService service = new AdminUserService(repository, audits::add, entry -> { });

        assertThatThrownBy(() -> service.changeStatus(99L, "DISABLED", ACTOR))
                .isInstanceOf(UserNotFoundException.class);
        assertThatThrownBy(() -> service.changeStatus(2L, "DISABLED", ACTOR))
                .isInstanceOf(UserNotFoundException.class);
        assertThat(repository.updates).isZero();
        assertThat(audits).isEmpty();
    }

    @Test
    void revealRequiresAReasonAndAuditsEvenWhenNoPhoneIsSet() {
        FakeRepository repository = new FakeRepository();
        repository.add(1L, AccountStatus.NORMAL, 0L, "138" + "0013" + "8000");
        repository.add(2L, AccountStatus.NORMAL, 0L, null);
        List<AdminUserAuditEntry> audits = new ArrayList<>();
        AdminUserService service = new AdminUserService(repository, audits::add, entry -> { });

        PhoneReveal revealed = service.revealPhone(1L, "  核对订单  ", ACTOR);
        assertThat(revealed.phone()).isEqualTo("138" + "0013" + "8000");
        assertThat(audits).hasSize(1);
        assertThat(audits.get(0).event()).isEqualTo(AdminUserAuditEvent.PHONE_REVEAL);
        assertThat(audits.get(0).reason()).isEqualTo("核对订单");

        assertThat(service.revealPhone(2L, "no phone configured", ACTOR).phone()).isNull();
        assertThat(audits).hasSize(2);

        assertThatThrownBy(() -> service.revealPhone(1L, "  ", ACTOR))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThat(audits).hasSize(2);
    }

    @Test
    void searchAuditsOnlyFullPhoneQueriesAndReturnsMaskedRows() {
        FakeRepository repository = new FakeRepository();
        repository.add(1L, AccountStatus.NORMAL, 0L, "138" + "0013" + "8000");
        List<AuthAuditEntry> access = new ArrayList<>();
        AdminUserService service = new AdminUserService(repository, entry -> { }, access::add);
        UserSearchCriteria withoutPhone = UserSearchCriteria.from(
                new com.jack.bytejudge.user.adminuser.application.command.SearchUsersCommand(
                        null, null, null, null, null, null, null));
        UserSearchCriteria withPhone = UserSearchCriteria.from(
                new com.jack.bytejudge.user.adminuser.application.command.SearchUsersCommand(
                        null, " " + "138" + "0013" + "8000" + " ", null, null, null, null, null));

        UserPage page = service.search(withoutPhone, ACTOR);
        assertThat(page.items()).extracting(UserListItem::phoneMasked).containsExactly("138****8000");
        assertThat(access).isEmpty();

        service.search(withPhone, ACTOR);
        assertThat(access).hasSize(1);
        assertThat(access.get(0).reason()).isEqualTo("USER_PHONE_SEARCH");
        assertThat(access.get(0).account()).isEqualTo("admin_one");
        assertThat(access.get(0).requestId()).isEqualTo("request-1");
    }

    private static final class FakeRepository implements AdminUserRepository {
        private final Map<Long, FakeUser> users = new LinkedHashMap<>();
        private int updates;

        void add(long id, AccountStatus status, long epoch, String phone) {
            users.put(id, new FakeUser(id, AccountRole.USER, status, epoch, phone));
        }

        @Override
        public long count(UserSearchCriteria criteria) {
            return users.size();
        }

        @Override
        public List<UserListItem> findPage(UserSearchCriteria criteria) {
            return users.values().stream()
                    .filter(user -> user.role == AccountRole.USER)
                    .map(user -> new UserListItem(user.id, "account_" + user.id, null,
                            com.jack.bytejudge.user.adminuser.domain.PhoneRules.mask(user.phone),
                            user.status, Instant.EPOCH, Instant.EPOCH))
                    .toList();
        }

        @Override
        public Optional<UserListItem> findVisible(long id) {
            return Optional.ofNullable(users.get(id))
                    .filter(user -> user.role == AccountRole.USER)
                    .map(user -> new UserListItem(user.id, "account_" + user.id, null,
                            null, user.status, Instant.EPOCH, Instant.EPOCH));
        }

        @Override
        public Optional<UserPhone> findPhone(long id) {
            return Optional.ofNullable(users.get(id))
                    .filter(user -> user.role == AccountRole.USER)
                    .map(user -> new UserPhone(user.phone));
        }

        @Override
        public StatusRow lockStatus(long id) {
            FakeUser user = users.get(id);
            if (user == null || user.role != AccountRole.USER) {
                return null;
            }
            return new StatusRow(id, user.status);
        }

        @Override
        public boolean changeStatus(long id, AccountStatus current, AccountStatus target) {
            FakeUser user = users.get(id);
            if (user == null || user.status != current) {
                return false;
            }
            updates++;
            user.status = target;
            if (target == AccountStatus.DISABLED) {
                user.authEpoch++;
            }
            return true;
        }
    }

    private static final class FakeUser {
        private final long id;
        private AccountRole role;
        private AccountStatus status;
        private long authEpoch;
        private final String phone;

        private FakeUser(long id, AccountRole role, AccountStatus status, long authEpoch, String phone) {
            this.id = id;
            this.role = role;
            this.status = status;
            this.authEpoch = authEpoch;
            this.phone = phone;
        }

        long authEpoch() {
            return authEpoch;
        }
    }
}
