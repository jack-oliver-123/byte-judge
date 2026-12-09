package com.jack.bytejudge.user.adminuser.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Code-point boundaries, not UTF-8 byte counts, decide profile text validity. */
class UserProfileRulesTest {

    @Test
    void nicknameAcceptsOneToThirtyCodePointsAfterTrimming() {
        assertThat(UserProfileRules.requireNickname("  张三  ")).isEqualTo("张三");
        assertThat(UserProfileRules.requireNickname("a")).isEqualTo("a");
        assertThat(UserProfileRules.requireNickname("a".repeat(30))).hasSize(30);
        assertThat(UserProfileRules.requireNickname("🔐".repeat(30))).hasSize(60);
        assertThatThrownBy(() -> UserProfileRules.requireNickname("  "))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> UserProfileRules.requireNickname(null))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> UserProfileRules.requireNickname("🔐".repeat(31)))
                .isInstanceOf(InvalidUserManagementRequestException.class);
    }

    @Test
    void reasonAcceptsOneToOneHundredCodePointsAfterTrimming() {
        assertThat(UserProfileRules.requireReason("  核对订单 ")).isEqualTo("核对订单");
        assertThat(UserProfileRules.requireReason("x".repeat(100))).hasSize(100);
        assertThat(UserProfileRules.requireReason("🔐".repeat(100))).hasSize(200);
        assertThatThrownBy(() -> UserProfileRules.requireReason("\t\n "))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> UserProfileRules.requireReason("x".repeat(101)))
                .isInstanceOf(InvalidUserManagementRequestException.class);
    }
}
