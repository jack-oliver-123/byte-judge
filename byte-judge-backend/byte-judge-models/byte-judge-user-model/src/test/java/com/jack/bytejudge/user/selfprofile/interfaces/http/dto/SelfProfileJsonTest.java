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
    void profileBodiesAcceptOnlyTheTwoOwnedFields() {
        var request = UpdateProfileRequest.parse(body("{\"nickname\":\"n\",\"bio\":null}"));
        assertThat(request.nickname()).isEqualTo("n");
        assertThat(request.bio()).isNull();
        for (String json : new String[]{
                "{\"nickname\":\"n\",\"bio\":null,\"role\":\"admin\"}",
                "{\"nickname\":\"n\",\"bio\":null,\"userId\":\"2\"}",
                "{\"nickname\":1,\"bio\":null}",
                "{\"nickname\":\"n\"} {}",
                "{\"nickname\":null,\"bio\":null}"}) {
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
