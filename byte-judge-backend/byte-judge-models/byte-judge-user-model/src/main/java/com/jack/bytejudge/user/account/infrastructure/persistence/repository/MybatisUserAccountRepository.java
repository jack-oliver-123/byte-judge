package com.jack.bytejudge.user.account.infrastructure.persistence.repository;

import com.jack.bytejudge.user.account.domain.AccountConflictException;
import com.jack.bytejudge.user.account.domain.repository.UserAccountRepository;
import com.jack.bytejudge.user.account.infrastructure.persistence.mapper.UserCreationMapper;
import org.springframework.dao.DuplicateKeyException;

public final class MybatisUserAccountRepository implements UserAccountRepository {
    private final UserCreationMapper mapper;

    public MybatisUserAccountRepository(UserCreationMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void createUser(String account, String passwordHash) {
        try {
            mapper.insertUser(account, passwordHash);
        } catch (DuplicateKeyException exception) {
            throw new AccountConflictException();
        }
    }
}
