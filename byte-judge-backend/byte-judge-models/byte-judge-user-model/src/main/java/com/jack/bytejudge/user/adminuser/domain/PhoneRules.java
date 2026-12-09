package com.jack.bytejudge.user.adminuser.domain;

/**
 * Contact phone normalization and display masking. Phone numbers are contact data only: they are
 * never used for authentication, lookup by prefix, or any other authority decision. No method here
 * logs or returns the full value except {@link #normalize(String)} at the write boundary.
 */
public final class PhoneRules {
    private PhoneRules() { }

    /** Returns the trimmed canonical value, or null for a blank input. */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.strip();
        int firstDigit = value.charAt(0) == '+' ? 1 : 0;
        int digits = value.length() - firstDigit;
        if (digits < 7 || digits > 15) {
            throw new InvalidUserManagementRequestException("Phone must contain 7-15 digits.");
        }
        for (int index = firstDigit; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current < '0' || current > '9') {
                throw new InvalidUserManagementRequestException("Phone must contain only ASCII digits.");
            }
        }
        return value;
    }

    /** The exact-match key: only a leading plus is removed; a possible 86 prefix is preserved. */
    public static String digits(String normalized) {
        if (normalized == null) {
            return null;
        }
        return normalized.startsWith("+") ? normalized.substring(1) : normalized;
    }

    /**
     * Display form: short values are fully hidden; otherwise at most the first three and last four
     * characters survive, with at least one replacement character in between.
     */
    public static String mask(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        int count = phone.codePointCount(0, phone.length());
        if (count <= 7) {
            return "*".repeat(count);
        }
        int headEnd = phone.offsetByCodePoints(0, 3);
        int tailStart = phone.offsetByCodePoints(0, count - 4);
        return phone.substring(0, headEnd) + "*".repeat(count - 7) + phone.substring(tailStart);
    }
}
