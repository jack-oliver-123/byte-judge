package com.jack.bytejudge.user.account;

import com.jack.bytejudge.user.account.domain.AccountInputException;
import com.jack.bytejudge.user.account.domain.SelfProfileRules;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FR-02 field rules: code-point bounds and trimmed/blank handling at the exact boundaries. */
class SelfProfileRulesTest {
    @Test
    void nicknameAndBioBoundariesAreCountedInCodePoints() {
        assertThat(SelfProfileRules.nickname(" 昵称 ")).isEqualTo("昵称");
        assertThat(SelfProfileRules.nickname("😀".repeat(30))).hasSize(60);
        assertThat(SelfProfileRules.bio(null)).isNull();
        assertThat(SelfProfileRules.bio("  ")).isEqualTo("  ");
        assertThat(SelfProfileRules.bio("a".repeat(500))).hasSize(500);
    }

    @Test
    void blankNicknameAndOverlongFieldsAreRejected() {
        assertThatThrownBy(() -> SelfProfileRules.nickname(" \t "))
                .isInstanceOf(AccountInputException.class);
        assertThatThrownBy(() -> SelfProfileRules.nickname("😀".repeat(31)))
                .isInstanceOf(AccountInputException.class);
        assertThatThrownBy(() -> SelfProfileRules.bio("😀".repeat(501)))
                .isInstanceOf(AccountInputException.class);
    }

    @Test
    void passwordChangeRequiresBothNewEntriesToMatchAndMeetThePasswordBounds() {
        assertThatThrownBy(() -> SelfProfileRules.newPassword("correct horse", "different"))
                .isInstanceOf(AccountInputException.class);
        assertThatThrownBy(() -> SelfProfileRules.newPassword("short", "short"))
                .isInstanceOf(AccountInputException.class);
        assertThat(SelfProfileRules.newPassword("correct horse", "correct horse"))
                .isEqualTo("correct horse");
    }
}
