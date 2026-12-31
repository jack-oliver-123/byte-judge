package com.jack.bytejudge.user.auth.interfaces.http.dto;

import com.jack.bytejudge.user.auth.interfaces.http.InvalidRequestException;
import com.jack.bytejudge.user.auth.interfaces.http.StrictJson;

/** Public ordinary-user registration body. Only these three fields are accepted. */
public record RegisterRequest(String account, String password, String confirmation) {
    public static RegisterRequest parse(byte[] body) {
        RegisterRequest request = StrictJson.read(body, RegisterRequest.class);
        if (request.account() == null || request.password() == null || request.confirmation() == null) {
            throw new InvalidRequestException();
        }
        return request;
    }
}
