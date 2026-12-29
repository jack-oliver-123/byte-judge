package com.jack.bytejudge.user.account.domain.repository;

/** Account creation port owned by the user service. */
public interface UserAccountRepository {
    /**
     * Inserts a new ordinary user with a normalized, unique account.
     *
     * @throws AccountConflictException when the account already exists
     */
    void createUser(String account, String passwordHash);
}
