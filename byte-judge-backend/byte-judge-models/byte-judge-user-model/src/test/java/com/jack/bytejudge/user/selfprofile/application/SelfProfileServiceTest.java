package com.jack.bytejudge.user.selfprofile.application;

import com.jack.bytejudge.user.account.application.port.PasswordHasher;
import com.jack.bytejudge.user.auth.application.port.AuthAudit;
import com.jack.bytejudge.user.auth.application.port.PasswordMatcher;
import com.jack.bytejudge.user.auth.domain.ConcurrentSelfServiceException;
import com.jack.bytejudge.user.auth.domain.PasswordMismatchException;
import com.jack.bytejudge.user.auth.domain.model.AuthAuditEntry;
import com.jack.bytejudge.user.selfprofile.application.port.SelfProfileRepository;
import com.jack.bytejudge.user.selfprofile.application.port.SelfProfileRepository.ProfileRow;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The authEpoch CAS is the all-session revocation: a stale session version must not win. */
class SelfProfileServiceTest {

    @Test
    void aWrongOldPasswordChangesNothingAndWritesNoAudit() {
        var repo = new FakeRepo();
        var audit = new FakeAudit();
        var service = new SelfProfileService(repo, (raw, hash) -> "expected".equals(hash),
                password -> "new-hash", audit);

        assertThatThrownBy(() -> service.changePassword(7L, "wrong", "new-password", "new-password", "req"))
                .isInstanceOf(PasswordMismatchException.class);
        assertThat(repo.passwordHash).isEqualTo("old-hash");
        assertThat(repo.authEpoch).isEqualTo(3L);
        assertThat(audit.entries).isEmpty();
    }

    @Test
    void aSuccessfulPasswordChangeAdvancesEpochAndAuditsOnce() {
        var repo = new FakeRepo();
        var audit = new FakeAudit();
        var service = new SelfProfileService(repo, (raw, hash) -> "old-hash".equals(hash),
                password -> "new-hash", audit);

        service.changePassword(7L, "old-password", "new-password", "new-password", "req");

        assertThat(repo.passwordHash).isEqualTo("new-hash");
        assertThat(repo.authEpoch).isEqualTo(4L);
        assertThat(audit.entries).hasSize(1);
        assertThat(audit.entries.getFirst().event().name()).isEqualTo("PASSWORD_CHANGE");
    }

    @Test
    void aConcurrentEpochChangeRefusesTheStalePasswordWrite() {
        var repo = new FakeRepo();
        repo.authEpoch = 4L; // another session already advanced the stored epoch
        var audit = new FakeAudit();
        var service = new SelfProfileService(repo, (raw, hash) -> "old-hash".equals(hash),
                password -> "new-hash", audit);

        assertThatThrownBy(() -> service.changePassword(7L, "old-password", "new-password", "new-password", "req"))
                .isInstanceOf(ConcurrentSelfServiceException.class);
        assertThat(repo.passwordHash).isEqualTo("old-hash");
        assertThat(audit.entries).isEmpty();
    }

    @Test
    void profileUpdateKeepsTheFieldWhitelistAndAudits() {
        var repo = new FakeRepo();
        var audit = new FakeAudit();
        var service = new SelfProfileService(repo, (raw, hash) -> false,
                password -> "new-hash", audit);

        var profile = service.update(7L, " 新昵称 ", "简介", " 13800138000 ", "req");

        assertThat(profile.nickname()).isEqualTo("新昵称");
        assertThat(profile.bio()).isEqualTo("简介");
        assertThat(profile.phone()).isEqualTo("13800138000");
        assertThat(repo.nickname).isEqualTo("新昵称");
        assertThat(repo.phone).isEqualTo("13800138000");
        assertThat(repo.phoneDigits).isEqualTo("13800138000");
        assertThat(repo.authEpoch).isEqualTo(3L);
        assertThat(audit.entries).hasSize(1);
        assertThat(audit.entries.getFirst().event().name()).isEqualTo("PROFILE_UPDATE");
    }

    private static final class FakeRepo implements SelfProfileRepository {
        long expectedEpoch = 3L;
        long authEpoch = 3L;
        String passwordHash = "old-hash";
        String nickname = "old";
        String bio;
        String phone;
        String phoneDigits;

        @Override
        public Optional<ProfileRow> find(long userId) {
            return Optional.of(new ProfileRow(userId, "member", "user", "normal", expectedEpoch,
                    passwordHash, nickname, bio, phone));
        }

        @Override
        public boolean changePassword(long userId, long expected, String hash) {
            if (expected != authEpoch) {
                return false;
            }
            authEpoch = expected + 1;
            passwordHash = hash;
            return true;
        }

        @Override
        public boolean updateProfile(long userId, String value, String text, String number, String digits) {
            nickname = value;
            bio = text;
            phone = number;
            phoneDigits = digits;
            return true;
        }
    }

    private static final class FakeAudit implements AuthAudit {
        final List<AuthAuditEntry> entries = new ArrayList<>();

        @Override
        public void record(AuthAuditEntry entry) {
            entries.add(entry);
        }
    }
}
