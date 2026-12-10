package com.jack.bytejudge.user.selfprofile.domain.model;

/** Safe own-profile projection; never includes role, status, phone, auth epoch or password hash. */
public record SelfProfile(String nickname, String bio) {
}
