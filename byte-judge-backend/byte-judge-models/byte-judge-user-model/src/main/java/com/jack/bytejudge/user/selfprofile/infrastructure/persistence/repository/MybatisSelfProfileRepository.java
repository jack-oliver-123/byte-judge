package com.jack.bytejudge.user.selfprofile.infrastructure.persistence.repository;

import com.jack.bytejudge.user.selfprofile.application.port.SelfProfileRepository;
import com.jack.bytejudge.user.selfprofile.infrastructure.persistence.mapper.SelfProfileMapper;

import java.util.Optional;

/** MyBatis adapter for the own-profile port; no SQL outside the mapper. */
public final class MybatisSelfProfileRepository implements SelfProfileRepository {
    private final SelfProfileMapper mapper;

    public MybatisSelfProfileRepository(SelfProfileMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ProfileRow> find(long userId) {
        return Optional.ofNullable(mapper.find(userId)).map(row -> new ProfileRow(row.id(), row.account(),
                row.role(), row.status(), row.authEpoch(), row.passwordHash(), row.nickname(), row.bio(),
                row.phone()));
    }

    @Override
    public boolean changePassword(long userId, long expectedEpoch, String passwordHash) {
        return mapper.changePassword(userId, expectedEpoch, passwordHash) == 1;
    }

    @Override
    public boolean updateProfile(long userId, String nickname, String bio, String phone, String phoneDigits) {
        return mapper.updateProfile(userId, nickname, bio, phone, phoneDigits) == 1;
    }
}
