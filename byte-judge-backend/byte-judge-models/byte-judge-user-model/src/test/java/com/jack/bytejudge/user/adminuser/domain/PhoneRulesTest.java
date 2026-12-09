package com.jack.bytejudge.user.adminuser.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhoneRulesTest {
    private static final String MOBILE = "138" + "0013" + "8000";
    private static final String PLUS_MOBILE = "+" + MOBILE;
    private static final String COUNTRY_MOBILE = "86" + MOBILE;

    @Test
    void normalizationTrimsAndKeepsAnOptionalLeadingPlus() {
        assertThat(PhoneRules.normalize("  " + MOBILE + "  ")).isEqualTo(MOBILE);
        assertThat(PhoneRules.normalize(" " + PLUS_MOBILE + " ")).isEqualTo(PLUS_MOBILE);
        assertThat(PhoneRules.normalize(null)).isNull();
        assertThat(PhoneRules.normalize("   ")).isNull();
    }

    @Test
    void digitsDropOnlyTheLeadingPlusAndPreserveAn86Prefix() {
        assertThat(PhoneRules.digits(PLUS_MOBILE)).isEqualTo(MOBILE);
        assertThat(PhoneRules.digits(COUNTRY_MOBILE)).isEqualTo(COUNTRY_MOBILE);
        assertThat(PhoneRules.digits(null)).isNull();
    }

    @Test
    void invalidPhoneShapesAreRejectedInsteadOfBeingSilentlyNormalized() {
        assertThatThrownBy(() -> PhoneRules.normalize("861" + " " + "3800" + "138000"))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> PhoneRules.normalize("138" + "-" + "00138000"))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> PhoneRules.normalize("++" + MOBILE))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> PhoneRules.normalize("123456"))
                .isInstanceOf(InvalidUserManagementRequestException.class).as("6 digits is below the minimum");
        assertThatThrownBy(() -> PhoneRules.normalize("1".repeat(16)))
                .isInstanceOf(InvalidUserManagementRequestException.class).as("16 digits exceeds the maximum");
    }

    @Test
    void boundaryLengthsAreAccepted() {
        assertThat(PhoneRules.normalize("1234567")).isEqualTo("1234567");
        assertThat(PhoneRules.normalize("123456789012345")).isEqualTo("123456789012345");
        assertThat(PhoneRules.normalize("+1234567")).isEqualTo("+1234567");
    }

    @Test
    void maskingHidesEveryCharacterForShortValues() {
        assertThat(PhoneRules.mask(null)).isNull();
        assertThat(PhoneRules.mask("")).isNull();
        assertThat(PhoneRules.mask("12345")).isEqualTo("*****");
        assertThat(PhoneRules.mask("1234567")).isEqualTo("*******");
    }

    @Test
    void maskingKeepsAtMostFirstThreeAndLastFourWithAtLeastOneHiddenCharacter() {
        assertThat(PhoneRules.mask("12345678")).isEqualTo("123" + "*" + "5678");
        assertThat(PhoneRules.mask(MOBILE)).isEqualTo("138" + "****" + "8000");
        assertThat(PhoneRules.mask(PLUS_MOBILE)).isEqualTo("+13" + "*****" + "8000");
        assertThat(PhoneRules.mask(COUNTRY_MOBILE)).isEqualTo("861" + "******" + "8000");
        assertThat(PhoneRules.mask("123456789012345")).isEqualTo("123" + "********" + "2345");
    }

    @Test
    void maskedValueNeverContainsTheWholeInput() {
        assertThat(PhoneRules.mask(MOBILE)).doesNotContain(MOBILE).contains("*");
    }
}
