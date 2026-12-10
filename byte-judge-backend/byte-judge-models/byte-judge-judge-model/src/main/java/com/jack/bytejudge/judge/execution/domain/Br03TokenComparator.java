package com.jack.bytejudge.judge.execution.domain;

/**
 * BR-03 raw-byte token comparison. Only the ASCII bytes {@code 0x09}-{@code 0x0D} and {@code 0x20}
 * separate tokens; leading, trailing and repeated separators are ignored, and the remaining tokens
 * are compared as raw byte sequences in order.
 *
 * <p>Nothing is normalised: no case folding, no numeric equivalence ({@code 1.0} is not {@code 1}),
 * no Unicode whitespace handling ({@code U+00A0} is an ordinary byte). An empty token sequence
 * matches only another empty token sequence, which is why an empty output and a whitespace-only
 * output are equal while an empty output and {@code 0} are not.
 */
public final class Br03TokenComparator {

    private Br03TokenComparator() {
    }

    /** True when both byte arrays produce the same ordered sequence of non-empty tokens. */
    public static boolean matches(byte[] actual, byte[] expected) {
        byte[] left = actual == null ? new byte[0] : actual;
        byte[] right = expected == null ? new byte[0] : expected;
        int leftIndex = 0;
        int rightIndex = 0;
        while (true) {
            Token leftToken = nextToken(left, leftIndex);
            Token rightToken = nextToken(right, rightIndex);
            if (leftToken == null || rightToken == null) {
                return leftToken == null && rightToken == null;
            }
            if (!leftToken.sameBytes(rightToken)) {
                return false;
            }
            leftIndex = leftToken.end();
            rightIndex = rightToken.end();
        }
    }

    private static Token nextToken(byte[] bytes, int from) {
        int start = from;
        while (start < bytes.length && isSeparator(bytes[start])) {
            start++;
        }
        if (start == bytes.length) {
            return null;
        }
        int end = start;
        while (end < bytes.length && !isSeparator(bytes[end])) {
            end++;
        }
        return new Token(bytes, start, end);
    }

    /** BR-03: only ASCII HT, LF, VT, FF, CR and SPACE separate tokens. */
    private static boolean isSeparator(byte value) {
        return value == 0x20 || (value >= 0x09 && value <= 0x0D);
    }

    private record Token(byte[] source, int start, int end) {

        boolean sameBytes(Token other) {
            int length = end - start;
            if (length != other.end - other.start) {
                return false;
            }
            for (int offset = 0; offset < length; offset++) {
                if (source[start + offset] != other.source[other.start + offset]) {
                    return false;
                }
            }
            return true;
        }
    }
}
