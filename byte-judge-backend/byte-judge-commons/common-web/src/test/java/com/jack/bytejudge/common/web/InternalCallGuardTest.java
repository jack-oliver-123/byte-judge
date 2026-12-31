package com.jack.bytejudge.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InternalCallGuardTest {

    private static final String CREDENTIAL = "0123456789abcdef0123456789abcdef";

    @Test
    void requiresMatchingServiceNameAndCredential() {
        var guard = new InternalCallGuard(java.util.Map.of("contest", CREDENTIAL));
        assertThat(guard.accepts(request("contest", CREDENTIAL))).isTrue();
        assertThat(guard.accepts(request("submission", CREDENTIAL))).isFalse();
        assertThat(guard.accepts(request("contest", "wrong-credential-that-is-long-enough-0000"))).isFalse();
        assertThat(guard.accepts(request("contest", null))).isFalse();
    }

    @Test
    void refusesMissingCredentialAtStartup() {
        assertThatThrownBy(() -> new InternalCallGuard(java.util.Map.of("contest", "short")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 characters");
    }

    private static MockHttpServletRequest request(String service, String credential) {
        var request = new MockHttpServletRequest();
        if (service != null) {
            request.addHeader("X-Internal-Service", service);
        }
        if (credential != null) {
            request.addHeader("X-Internal-Credential", credential);
        }
        return request;
    }
}
