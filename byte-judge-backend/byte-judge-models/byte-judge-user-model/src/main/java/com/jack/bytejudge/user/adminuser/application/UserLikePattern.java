package com.jack.bytejudge.user.adminuser.application;

import java.util.Locale;

/**
 * Builds literal SQL LIKE contains patterns. The escape character {@code !} makes {@code %},
 * {@code _} and {@code !} in operator text match themselves; every value is still bound as a
 * parameter. Account keywords are lowercased first because stored accounts are normalized.
 */
public final class UserLikePattern {
    private UserLikePattern() { }

    /** Returns the bound pattern, or null when the field must be omitted. */
    public static String contains(String raw, boolean lowercase) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.strip();
        if (lowercase) {
            value = value.toLowerCase(Locale.ROOT);
        }
        return "%" + escape(value) + "%";
    }

    public static String escape(String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '!' || current == '%' || current == '_') {
                escaped.append('!');
            }
            escaped.append(current);
        }
        return escaped.toString();
    }
}
