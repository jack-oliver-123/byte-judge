package com.jack.bytejudge.user.selfprofile.interfaces.http.dto;

import com.jack.bytejudge.user.auth.interfaces.http.InvalidRequestException;
import com.jack.bytejudge.user.auth.interfaces.http.StrictJson;

/** Own-profile body. Only nickname and bio are accepted; null bio clears the field. */
public record UpdateProfileRequest(String nickname, String bio) {
    public static UpdateProfileRequest parse(byte[] body) {
        UpdateProfileRequest request = StrictJson.read(body, UpdateProfileRequest.class);
        if (request.nickname() == null) {
            throw new InvalidRequestException();
        }
        return request;
    }
}
