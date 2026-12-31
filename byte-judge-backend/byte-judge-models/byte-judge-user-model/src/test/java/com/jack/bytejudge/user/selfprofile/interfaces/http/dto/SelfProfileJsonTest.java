package com.jack.bytejudge.user.selfprofile.interfaces.http.dto;

import com.jack.bytejudge.user.auth.interfaces.http.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Strict-body boundary: no role, status or identity field may be smuggled into self-service. */
class SelfProfileJsonTest {
    private static byte[] body(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void profileBodiesAcceptOnlyTheThreeOwnedFields() {
        var request = UpdateProfileRequest.parse(body("{\"nickname\":\"n\",\"bio\":null,\"phone\":null}"));
        assertThat(request.nickname()).isEqualTo("n");
        assertThat(request.bio()).isNull();
        assertThat(request.phone()).isNull();
        var withPhone = UpdateProfileRequest.parse(body("{\"nickname\":\"n\",\"bio\":null,\"phone\":\" 13800138000 \"}"));
        assertThat(withPhone.phone()).isEqualTo(" 13800138000 ");
        for (String json : new String[]{
                "{\"nickname\":\"n\",\"bio\":null,\"phone\":null,\"role\":\"admin\"}",
                "{\"nickname\":\"n\",\"bio\":null,\"phone\":null,\"userId\":\"2\"}",
                "{\"nickname\":1,\"bio\":null,\"phone\":null}",
                "{\"nickname\":\"n\",\"bio\":null,\"phone\":null} {}",
                "{\"nickname\":\"n\",\"bio\":null,\"phone\":123}",
                "{\"nickname\":null,\"bio\":null,\"phone\":null}"}) {
            assertThatThrownBy(() -> UpdateProfileRequest.parse(body(json)))
                    .as(json).isInstanceOf(InvalidRequestException.class);
        }
    }

    @Test
    void passwordBodiesAcceptOnlyTheThreePasswordFields() {
        var request = ChangePasswordRequest.parse(body("{\"oldPassword\":\"a\",\"newPassword\":\"b\",\"confirmation\":\"b\"}"));
        assertThat(request.oldPassword()).isEqualTo("a");
        for (String json : new String[]{
                "{\"oldPassword\":\"a\",\"newPassword\":\"b\",\"confirmation\":\"b\",\"role\":\"admin\"}",
                "{\"oldPassword\":true,\"newPassword\":\"b\",\"confirmation\":\"b\"}",
                "{\"oldPassword\":\"a\",\"newPassword\":\"b\"}"}) {
            assertThatThrownBy(() -> ChangePasswordRequest.parse(body(json)))
                    .as(json).isInstanceOf(InvalidRequestException.class);
        }
    }
}
