package com.jack.bytejudge.judge.execution.domain;

/** Truncates evidence and failure text to the bounds the problem service can store. */
public final class EvidenceText {

    /** Matches {@code problem_validation_case_result.evidenceSummary VARCHAR(512)}. */
    public static final int SUMMARY_LIMIT = 512;
    /** Matches {@code problem_validation_case_result.failureReason VARCHAR(256)}. */
    public static final int REASON_LIMIT = 256;

    private static final String TRUNCATION_MARK = "...(truncated)";

    private EvidenceText() {
    }

    public static String summary(String value) {
        return bound(value, SUMMARY_LIMIT);
    }

    public static String reason(String value) {
        return bound(value, REASON_LIMIT);
    }

    /** Collapses control characters and whitespace so one diagnostic stays on one readable line. */
    public static String oneLine(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("\\s+", " ").strip();
    }

    private static String bound(String value, int limit) {
        if (value == null) {
            return null;
        }
        if (value.length() <= limit) {
            return value;
        }
        return value.substring(0, Math.max(0, limit - TRUNCATION_MARK.length())) + TRUNCATION_MARK;
    }
}
