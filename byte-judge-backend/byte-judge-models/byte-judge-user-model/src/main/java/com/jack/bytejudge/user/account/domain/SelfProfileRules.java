package com.jack.bytejudge.user.account.domain;

/** Code-point bounded text fields owned by the ordinary user's own profile. */
public final class SelfProfileRules {
    private SelfProfileRules() { }

    /** A nickname must contain 1-30 non-blank Unicode code points and is stored trimmed. */
    public static String nickname(String raw) {
        if (raw == null) {
            throw new AccountInputException("Nickname is required.");
        }
        String value = raw.strip();
        int count = value.codePointCount(0, value.length());
        if (value.isBlank() || count < 1 || count > 30) {
            throw new AccountInputException("Nickname must contain 1-30 non-blank code points.");
        }
        return value;
    }

    /** A bio is optional, may be blank and is limited to 500 Unicode code points. */
    public static String bio(String raw) {
        if (raw == null) {
            return null;
        }
        int count = raw.codePointCount(0, raw.length());
        if (count > 500) {
            throw new AccountInputException("Bio must contain at most 500 code points.");
        }
        return raw;
    }

    /** Passwords changes reuse the account bounds and require the two new entries to match. */
    public static String newPassword(String raw, String confirmation) {
        if (raw == null || confirmation == null || !raw.equals(confirmation)) {
            throw new AccountInputException("New password entries must match.");
        }
        AccountRules.validatePasswordForChange(raw.toCharArray());
        return raw;
    }
}
