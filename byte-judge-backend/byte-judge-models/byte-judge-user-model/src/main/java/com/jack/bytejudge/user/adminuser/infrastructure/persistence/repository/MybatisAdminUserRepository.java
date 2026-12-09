package com.jack.bytejudge.user.adminuser.infrastructure.persistence.repository;

import com.jack.bytejudge.user.account.domain.AccountStatus;
import com.jack.bytejudge.user.adminuser.application.UserSearchCriteria;
import com.jack.bytejudge.user.adminuser.application.port.AdminUserRepository;
import com.jack.bytejudge.user.adminuser.domain.PhoneRules;
import com.jack.bytejudge.user.adminuser.domain.model.UserListItem;
import com.jack.bytejudge.user.adminuser.infrastructure.persistence.mapper.AdminUserMapper;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** MyBatis adapter: the only place where stored account rows become management projections. */
public final class MybatisAdminUserRepository implements AdminUserRepository {
    private final AdminUserMapper mapper;

    public MybatisAdminUserRepository(AdminUserMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public long count(UserSearchCriteria criteria) {
        return mapper.count(criteria.id(), criteria.phoneDigits(), criteria.nicknamePattern(),
                criteria.accountPattern(), storedStatus(criteria));
    }

    @Override
    public List<UserListItem> findPage(UserSearchCriteria criteria) {
        return mapper.findPage(criteria.id(), criteria.phoneDigits(), criteria.nicknamePattern(),
                        criteria.accountPattern(), storedStatus(criteria), criteria.offset(),
                        criteria.pageSize())
                .stream().map(MybatisAdminUserRepository::toListItem).toList();
    }

    @Override
    public Optional<UserListItem> findVisible(long id) {
        return Optional.ofNullable(mapper.findVisible(id)).map(MybatisAdminUserRepository::toListItem);
    }

    @Override
    public Optional<UserPhone> findPhone(long id) {
        return Optional.ofNullable(mapper.findPhone(id))
                .map(row -> new UserPhone(row.phone()));
    }

    @Override
    public StatusRow lockStatus(long id) {
        String stored = mapper.lockStatus(id);
        return stored == null ? null : new StatusRow(id, AccountStatus.fromStored(stored));
    }

    @Override
    public boolean changeStatus(long id, AccountStatus current, AccountStatus target) {
        int changed = target == AccountStatus.DISABLED ? mapper.disable(id) : mapper.enable(id);
        return changed == 1;
    }

    private static String storedStatus(UserSearchCriteria criteria) {
        return criteria.status() == null ? null : criteria.status().storedName();
    }

    private static UserListItem toListItem(AdminUserMapper.UserRow row) {
        return new UserListItem(row.id(), row.account(), row.nickname(),
                PhoneRules.mask(row.phoneDigits()), AccountStatus.fromStored(row.status()),
                instant(row.createdAt()), instant(row.updatedAt()));
    }

    private static java.time.Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
