package com.jack.bytejudge.user.adminuser.interfaces.http.vo;

import com.jack.bytejudge.user.adminuser.application.result.PhoneReveal;

/** The only response shape permitted to carry a full phone number. */
public record PhoneRevealView(String id, String phone) {
    public static PhoneRevealView from(PhoneReveal reveal) {
        return new PhoneRevealView(Long.toString(reveal.id()), reveal.phone());
    }
}
