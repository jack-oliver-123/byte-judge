package com.jack.bytejudge.user.selfprofile.application;

import com.jack.bytejudge.user.account.application.port.PasswordHasher;
import com.jack.bytejudge.user.account.domain.AccountInputException;
import com.jack.bytejudge.user.account.domain.SelfProfileRules;
import com.jack.bytejudge.user.adminuser.domain.PhoneRules;
import com.jack.bytejudge.user.auth.application.port.AuthAudit;
import com.jack.bytejudge.user.auth.application.port.PasswordMatcher;
import com.jack.bytejudge.user.auth.domain.ConcurrentSelfServiceException;
import com.jack.bytejudge.user.auth.domain.PasswordMismatchException;
import com.jack.bytejudge.user.auth.domain.model.AuthAuditEntry;
import com.jack.bytejudge.user.auth.domain.model.AuthEvent;
import com.jack.bytejudge.user.auth.domain.model.AuthOutcome;
import com.jack.bytejudge.user.selfprofile.application.port.SelfProfileRepository;
import com.jack.bytejudge.user.selfprofile.application.port.SelfProfileRepository.ProfileRow;
import com.jack.bytejudge.user.selfprofile.domain.model.SelfProfile;
import org.springframework.transaction.annotation.Transactional;

/**
 * Own-profile use cases. The password write advances authEpoch in one conditional statement, so a
 * concurrent change using the same session version cannot overwrite another change. The controller
 * invalidates the current HTTP session only after this transaction commits.
 */
public class SelfProfileService {
    private final SelfProfileRepository profiles;
    private final PasswordMatcher passwords;
    private final PasswordHasher hasher;
    private final AuthAudit audit;

    public SelfProfileService(SelfProfileRepository profiles, PasswordMatcher passwords,
                              PasswordHasher hasher, AuthAudit audit) {
        this.profiles = profiles;
        this.passwords = passwords;
        this.hasher = hasher;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public SelfProfile profile(long userId) {
        ProfileRow row = require(userId);
        return new SelfProfile(row.nickname(), row.bio(), row.phone());
    }

    @Transactional
    public SelfProfile update(long userId, String rawNickname, String rawBio, String rawPhone, String requestId) {
        ProfileRow row = require(userId);
        String nickname = SelfProfileRules.nickname(rawNickname);
        String bio = SelfProfileRules.bio(rawBio);
        String phone = PhoneRules.normalize(rawPhone);
        if (!profiles.updateProfile(userId, nickname, bio, phone, PhoneRules.digits(phone))) {
            throw new ConcurrentSelfServiceException();
        }
        audit.record(new AuthAuditEntry(AuthEvent.PROFILE_UPDATE, AuthOutcome.SUCCESS,
                userId, row.account(), null, requestId));
        return new SelfProfile(nickname, bio, phone);
    }

    @Transactional
    public void changePassword(long userId, String rawOldPassword, String rawNewPassword,
                               String rawConfirmation, String requestId) {
        ProfileRow row = require(userId);
        String newPassword = SelfProfileRules.newPassword(rawNewPassword, rawConfirmation);
        // A wrong old password must leave the row, the epoch and the audit trail untouched.
        if (rawOldPassword == null || !passwords.matches(rawOldPassword.toCharArray(), row.passwordHash())) {
            throw new PasswordMismatchException();
        }
        if (!profiles.changePassword(userId, row.authEpoch(), hasher.hash(newPassword.toCharArray()))) {
            throw new ConcurrentSelfServiceException();
        }
        audit.record(new AuthAuditEntry(AuthEvent.PASSWORD_CHANGE, AuthOutcome.SUCCESS,
                userId, row.account(), null, requestId));
    }

    private ProfileRow require(long userId) {
        ProfileRow row = profiles.find(userId)
                .orElseThrow(() -> new AccountInputException("Account not found."));
        if (!row.isNormalUser()) {
            throw new AccountInputException("Account is not available for self-service.");
        }
        return row;
    }
}
