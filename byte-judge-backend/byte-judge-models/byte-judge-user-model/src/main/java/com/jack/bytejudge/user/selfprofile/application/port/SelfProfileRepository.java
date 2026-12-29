package com.jack.bytejudge.user.selfprofile.application.port;

import java.util.Optional;

/** Own-profile facts and conditional writes for the authenticated ordinary user. */
public interface SelfProfileRepository {

    Optional<ProfileRow> find(long userId);

    /** CAS on authEpoch: no other session may have already used this epoch for a password change. */
    boolean changePassword(long userId, long expectedEpoch, String passwordHash);

    boolean updateProfile(long userId, String nickname, String bio, String phone, String phoneDigits);

    record ProfileRow(long id, String account, String role, String status, long authEpoch,
                      String passwordHash, String nickname, String bio, String phone) {
        public boolean isNormalUser() {
            return "user".equals(role) && "normal".equals(status);
        }
    }
}
