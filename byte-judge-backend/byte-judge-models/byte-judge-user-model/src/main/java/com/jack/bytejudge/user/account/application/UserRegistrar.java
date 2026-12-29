package com.jack.bytejudge.user.account.application;

import com.jack.bytejudge.user.account.application.port.PasswordHasher;
import com.jack.bytejudge.user.account.domain.AccountRules;
import com.jack.bytejudge.user.account.domain.repository.UserAccountRepository;

/** Public registration: always creates a normal ordinary-user account. */
public final class UserRegistrar {
    private final UserAccountRepository accounts;
    private final PasswordHasher passwords;

    public UserRegistrar(UserAccountRepository accounts, PasswordHasher passwords) {
        this.accounts = accounts;
        this.passwords = passwords;
    }

    public String register(String account, char[] password, char[] confirmation) {
        String normalized = AccountRules.validateRegistration(account, password, confirmation);
        try {
            accounts.createUser(normalized, passwords.hash(password));
        } finally {
            java.util.Arrays.fill(password, '\0');
            java.util.Arrays.fill(confirmation, '\0');
        }
        return normalized;
    }
}
