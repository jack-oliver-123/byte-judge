package com.jack.bytejudge.judge.execution.domain;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The seven checks recorded for the prototype's BR-03 comparator, plus the byte-level cases that make
 * "raw bytes, ASCII separators only" concrete. Each assertion names the rule it protects, so a change
 * that starts normalising Unicode whitespace or numeric formats fails here.
 */
class Br03TokenComparatorTest {

    @Test
    void asciiWhitespaceIsTheOnlySeparatorAndRepeatsCollapse() {
        assertThat(matches("1  2\n", "1\t2")).isTrue();
        assertThat(matches("a\r\nb\u000bc\u000cd", "a b c d")).isTrue();
        assertThat(matches("  7 8  ", "7 8")).isTrue();
    }

    @Test
    void numericFormatsAndCaseAreNotNormalised() {
        assertThat(matches("1.0\n", "1\n")).isFalse();
        assertThat(matches("A\n", "a\n")).isFalse();
        assertThat(matches("0x10\n", "16\n")).isFalse();
    }

    @Test
    void nonAsciiWhitespaceIsAnOrdinaryByte() {
        // U+00A0 is not in 0x09-0x0D/0x20, so it stays inside a token and makes the sequences differ.
        assertThat(matches("1\u00a02\n", "1 2\n")).isFalse();
    }

    @Test
    void emptyAndWhitespaceOnlyOutputsMatchEachOtherButNotRealContent() {
        assertThat(matches("", "")).isTrue();
        assertThat(matches(" \t\r\n ", "")).isTrue();
        assertThat(matches("", "0")).isFalse();
        assertThat(matches("0", "")).isFalse();
    }

    @Test
    void nullIsTreatedAsEmptyOutputNotAsUnknown() {
        assertThat(Br03TokenComparator.matches(null, new byte[0])).isTrue();
        assertThat(Br03TokenComparator.matches(null, utf8("x"))).isFalse();
    }

    @Test
    void tokensAreComparedAsBytesSoInvalidUtf8IsNotFolded() {
        // One token containing a byte that is not valid UTF-8. Comparing it with the same bytes
        // wrapped in separators must match; comparing it with the U+FFFD replacement bytes must not.
        byte[] actual = {0x41, (byte) 0xFF, 0x42};
        byte[] sameWithSeparators = {0x20, 0x41, (byte) 0xFF, 0x42, 0x0A};
        byte[] replacementCharacter = {0x41, (byte) 0xEF, (byte) 0xBF, (byte) 0xBD, 0x42};

        assertThat(Br03TokenComparator.matches(actual, sameWithSeparators)).isTrue();
        assertThat(Br03TokenComparator.matches(actual, replacementCharacter)).isFalse();
    }

    @Test
    void aTrailingSeparatorDoesNotChangeTheSequence() {
        assertThat(matches("3\n", "3")).isTrue();
        assertThat(matches("3 4\n", "3 4")).isTrue();
        assertThat(matches("3 4\n", "3 5")).isFalse();
    }

    private static boolean matches(String actual, String expected) {
        return Br03TokenComparator.matches(utf8(actual), utf8(expected));
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
