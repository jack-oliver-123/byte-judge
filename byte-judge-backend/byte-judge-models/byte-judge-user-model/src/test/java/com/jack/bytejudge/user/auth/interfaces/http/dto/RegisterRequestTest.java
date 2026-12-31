package com.jack.bytejudge.user.auth.interfaces.http.dto;

import com.jack.bytejudge.user.auth.interfaces.http.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Public registration body: strict JSON and no client-chosen role or status. */
class RegisterRequestTest {
    private static byte[] body(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void onlyTheThreeRegistrationFieldsAreAccepted() {
        var request = RegisterRequest.parse(body(
                "{\"account\":\" Alice \",\"password\":\"correct horse\",\"confirmation\":\"correct horse\"}"));
        assertThat(request.account()).isEqualTo(" Alice ");
        assertThat(request.password()).isEqualTo("correct horse");
        assertThat(request.confirmation()).isEqualTo("correct horse");
    }

    @Test
    void extraFieldsWrongTypesAndMissingFieldsAreRejected() {
        for (String json : new String[]{
                "{\"account\":\"alice\",\"password\":\"correct horse\",\"confirmation\":\"correct horse\",\"role\":\"admin\"}",
                "{\"account\":\"alice\",\"password\":\"correct horse\",\"confirmation\":\"correct horse\",\"status\":\"normal\"}",
                "{\"account\":\"alice\",\"password\":\"correct horse\",\"confirmation\":\"correct horse\",\"authEpoch\":1}",
                "{\"account\":\"alice\",\"password\":123,\"confirmation\":\"correct horse\"}",
                "{\"account\":\"alice\",\"password\":\"correct horse\"}",
                "{\"account\":\"alice\",\"password\":\"correct horse\",\"confirmation\":\"correct horse\"} {}",
                "{\"account\":\"alice\",\"account\":\"bob\",\"password\":\"correct horse\",\"confirmation\":\"correct horse\"}"}) {
            assertThatThrownBy(() -> RegisterRequest.parse(body(json)))
                    .as(json).isInstanceOf(InvalidRequestException.class);
        }
    }
}
