package com.jack.bytejudge.judge.sandbox;

import java.util.Objects;

/**
 * A failed go-judge call. Every failure mode of the sandbox access layer ends here: an unreachable
 * endpoint, a non-2xx status, or a body that cannot be decoded into the agreed JSON.
 *
 * <p>The exception keeps the three facts a caller needs to decide what happened without re-reading
 * the sandbox: which call failed, whether the sandbox answered at all (and with which status), and a
 * bounded excerpt of what it actually said. It is never thrown for a sandbox-reported verdict such
 * as {@code Time Limit Exceeded} or {@code Nonzero Exit Status}; those are ordinary results.
 */
public final class SandboxException extends RuntimeException {

    /** Which go-judge endpoint failed. */
    public enum Stage {
        VERSION,
        RUN,
        FETCH_FILE,
        DELETE_FILE
    }

    /** Reported as the HTTP status when the request produced no response at all. */
    public static final int NO_HTTP_STATUS = -1;

    private static final int RAW_SNIPPET_LIMIT = 512;
    private static final String TRUNCATION_MARK = "...(truncated)";

    private final Stage stage;
    private final int httpStatus;
    private final String detail;
    private final String rawSnippet;

    public SandboxException(Stage stage, int httpStatus, String detail, String rawSnippet, Throwable cause) {
        super(buildMessage(stage, httpStatus, detail, rawSnippet), cause);
        this.stage = Objects.requireNonNull(stage, "stage");
        this.httpStatus = httpStatus;
        this.detail = detail == null ? "" : detail;
        this.rawSnippet = rawSnippet == null ? "" : rawSnippet;
    }

    public SandboxException(Stage stage, int httpStatus, String detail, String rawSnippet) {
        this(stage, httpStatus, detail, rawSnippet, null);
    }

    public Stage stage() {
        return stage;
    }

    /** The HTTP status the sandbox returned, or {@link #NO_HTTP_STATUS} when it never answered. */
    public int httpStatus() {
        return httpStatus;
    }

    /** A short description of what was wrong with the call or the response. */
    public String detail() {
        return detail;
    }

    /** A bounded excerpt of the raw response body or transport message, never {@code null}. */
    public String rawSnippet() {
        return rawSnippet;
    }

    public boolean hasHttpStatus() {
        return httpStatus != NO_HTTP_STATUS;
    }

    /** Bounds a raw body or transport message so the failure stays readable in logs. */
    public static String snippet(String raw) {
        if (raw == null) {
            return "";
        }
        if (raw.length() <= RAW_SNIPPET_LIMIT) {
            return raw;
        }
        return raw.substring(0, RAW_SNIPPET_LIMIT) + TRUNCATION_MARK;
    }

    private static String buildMessage(Stage stage, int httpStatus, String detail, String rawSnippet) {
        String status = httpStatus == NO_HTTP_STATUS ? "no HTTP response" : "HTTP " + httpStatus;
        StringBuilder message = new StringBuilder("go-judge ").append(stage)
                .append(" call failed (").append(status).append("): ")
                .append(detail == null || detail.isBlank() ? "unexpected response" : detail);
        String snippet = snippet(rawSnippet);
        if (!snippet.isBlank()) {
            message.append(" | raw: ").append(snippet);
        }
        return message.toString();
    }
}
