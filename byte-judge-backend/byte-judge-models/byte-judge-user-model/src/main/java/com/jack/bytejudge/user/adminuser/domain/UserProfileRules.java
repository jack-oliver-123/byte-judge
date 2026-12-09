package com.jack.bytejudge.user.adminuser.domain;

/** Code-point bounded, trimmed text fields owned by the user-management slice. */
public final class UserProfileRules {
    private UserProfileRules() { }

    public static String requireNickname(String raw) {
        String value = trimmed(raw, 30, "Nickname");
        if (value == null) {
            throw new InvalidUserManagementRequestException("Nickname is required.");
        }
        return value;
    }

    /** The operator-supplied purpose of a phone reveal; stored verbatim after trimming. */
    public static String requireReason(String raw) {
        String value = trimmed(raw, 100, "Reason");
        if (value == null) {
            throw new InvalidUserManagementRequestException("Reason is required.");
        }
        return value;
    }

    private static String trimmed(String raw, int maximum, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.strip();
        int count = value.codePointCount(0, value.length());
        if (count > maximum) {
            throw new InvalidUserManagementRequestException(field + " exceeds " + maximum + " code points.");
        }
        return value;
    }
}
