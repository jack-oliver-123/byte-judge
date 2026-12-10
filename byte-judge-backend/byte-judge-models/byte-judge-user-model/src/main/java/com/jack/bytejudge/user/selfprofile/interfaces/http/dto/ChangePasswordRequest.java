package com.jack.bytejudge.user.selfprofile.interfaces.http.dto;

import com.jack.bytejudge.user.auth.interfaces.http.InvalidRequestException;
import com.jack.bytejudge.user.auth.interfaces.http.StrictJson;

/** Password change body: old password plus two new entries. No identity or role field is accepted. */
public record ChangePasswordRequest(String oldPassword, String newPassword, String confirmation) {
    public static ChangePasswordRequest parse(byte[] body) {
        ChangePasswordRequest request = StrictJson.read(body, ChangePasswordRequest.class);
        if (request.oldPassword() == null || request.newPassword() == null || request.confirmation() == null) {
            throw new InvalidRequestException();
        }
        return request;
    }
}
