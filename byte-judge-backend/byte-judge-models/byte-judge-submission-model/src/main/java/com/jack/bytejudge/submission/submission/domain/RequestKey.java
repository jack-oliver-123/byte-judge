package com.jack.bytejudge.submission.submission.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** BR-06: one requestKey yields one submission; the same key with another payload is a conflict. */
public final class RequestKey {
    private RequestKey() { }

    public static String digest(String requestKey, long problemId, long readVersionId,
                                String language, String environmentId, String sourceCode) {
        if (requestKey == null || requestKey.isBlank() || requestKey.length() > 128) {
            throw new InvalidSubmissionException("Invalid requestKey.");
        }
        String canonical = requestKey + '\u0000' + problemId + '\u0000' + readVersionId + '\u0000'
                + language + '\u0000' + environmentId + '\u0000' + sourceCode;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
