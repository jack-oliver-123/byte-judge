package com.jack.bytejudge.user.selfprofile.interfaces.http.vo;

import com.jack.bytejudge.user.selfprofile.domain.model.SelfProfile;

/** Safe own-profile response; null bio means the field has not been set. */
public record SelfProfileView(String nickname, String bio) {
    public static SelfProfileView of(SelfProfile profile) {
        return new SelfProfileView(profile.nickname(), profile.bio());
    }
}
