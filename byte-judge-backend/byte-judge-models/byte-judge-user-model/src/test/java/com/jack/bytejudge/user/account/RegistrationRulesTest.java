package com.jack.bytejudge.user.account;

import com.jack.bytejudge.user.account.application.UserRegistrar;
import com.jack.bytejudge.user.account.domain.AccountConflictException;
import com.jack.bytejudge.user.account.domain.AccountInputException;
import com.jack.bytejudge.user.account.domain.AccountRules;
import com.jack.bytejudge.user.account.domain.repository.UserAccountRepository;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FR-01 registration boundaries and the always-ordinary-user contract. */
class RegistrationRulesTest {
    @Test
    void accountNormalizesAndEnforcesAsciiBounds() {
        assertThat(AccountRules.validateAccount(" Alice ")).isEqualTo("alice");
        assertThat(AccountRules.validateAccount("A".repeat(32))).isEqualTo("a".repeat(32));
        for (String account : new String[]{"abc", "a".repeat(33), "中文名", "a-b", "a b", null}) {
            assertThatThrownBy(() -> AccountRules.validateAccount(account))
                    .as(String.valueOf(account)).isInstanceOf(AccountInputException.class);
        }
    }

    @Test
    void passwordCodePointsAndConfirmationMatch() {
        assertThat(AccountRules.validateRegistration("Alice", "😀".repeat(8).toCharArray(),
                "😀".repeat(8).toCharArray())).isEqualTo("alice");
        assertThat(AccountRules.validateRegistration("Alice", "a".repeat(64).toCharArray(),
                "a".repeat(64).toCharArray())).isEqualTo("alice");
        assertThatThrownBy(() -> AccountRules.validateRegistration("Alice",
                "😀".repeat(7).toCharArray(), "😀".repeat(7).toCharArray()))
                .isInstanceOf(AccountInputException.class);
        assertThatThrownBy(() -> AccountRules.validateRegistration("Alice",
                "a".repeat(65).toCharArray(), "a".repeat(65).toCharArray()))
                .isInstanceOf(AccountInputException.class);
        assertThatThrownBy(() -> AccountRules.validateRegistration("Alice",
                "correct horse".toCharArray(), "different horse".toCharArray()))
                .isInstanceOf(AccountInputException.class);
    }

    @Test
    void registrarPersistsNormalizedAccountAndArgon2HashOnly() {
        var accounts = new FakeAccounts();
        var registrar = new UserRegistrar(accounts, password -> "argon2$" + new String(password));
        assertThat(registrar.register(" Alice ",
                "correct horse".toCharArray(), "correct horse".toCharArray())).isEqualTo("alice");
        assertThat(accounts.created).containsExactly("alice");
        assertThat(accounts.hashes).containsExactly("argon2$correct horse");
    }

    @Test
    void duplicateAccountIsReportedAsConflict() {
        var accounts = new FakeAccounts();
        accounts.exists = true;
        var registrar = new UserRegistrar(accounts, password -> "argon2$" + new String(password));
        assertThatThrownBy(() -> registrar.register("alice",
                "correct horse".toCharArray(), "correct horse".toCharArray()))
                .isInstanceOf(AccountConflictException.class);
        assertThat(accounts.created).isEmpty();
    }

    private static final class FakeAccounts implements UserAccountRepository {
        final List<String> created = new ArrayList<>();
        final List<String> hashes = new ArrayList<>();
        boolean exists;

        @Override
        public void createUser(String account, String passwordHash) {
            if (exists) {
                throw new AccountConflictException();
            }
            created.add(account);
            hashes.add(passwordHash);
        }
    }
}
