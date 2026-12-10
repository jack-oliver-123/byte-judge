package com.jack.bytejudge.problem.publication.domain;

/**
 * A published version cannot be read back as the content it was published with.
 *
 * <p>This is deliberately a failure and never a fallback to the current draft. Serving the draft
 * would answer with content the version was not proven against — silently wrong for the student
 * and worse than an error, because it looks like a successful read. The three causes are reported
 * separately so the administrator knows whether to re-publish or to repair the volume:
 *
 * <ul>
 *   <li>{@code LEGACY_UNRECOVERABLE} — published before snapshots existed (pre-V9), no snapshot;
 *   <li>{@code SNAPSHOT_MISSING} — a {@code CAPTURED} row whose snapshot is absent (inconsistent
 *       database, not a content problem);
 *   <li>{@code DIGEST_MISMATCH} — the snapshot exists but no longer rebuilds the published
 *       fingerprint, or a referenced object is missing / has the wrong size / the wrong digest.
 * </ul>
 */
public final class UnreadableVersionException extends RuntimeException {
    public enum Reason {
        LEGACY_UNRECOVERABLE,
        SNAPSHOT_MISSING,
        DIGEST_MISMATCH
    }

    private final Reason reason;
    private final long versionId;

    public UnreadableVersionException(Reason reason, long versionId, String detail) {
        super(messageFor(reason, versionId, detail), null, false, false);
        this.reason = reason;
        this.versionId = versionId;
    }

    public Reason reason() {
        return reason;
    }

    public long versionId() {
        return versionId;
    }

    private static String messageFor(Reason reason, long versionId, String detail) {
        String suffix = detail == null || detail.isBlank() ? "" : " (" + detail + ")";
        return switch (reason) {
            case LEGACY_UNRECOVERABLE -> "Version " + versionId
                    + " was published before content snapshots existed and cannot be served"
                    + suffix + ".";
            case SNAPSHOT_MISSING -> "Version " + versionId
                    + " is marked as captured but its snapshot is missing" + suffix + ".";
            case DIGEST_MISMATCH -> "Version " + versionId
                    + " no longer matches its published content digest" + suffix + ".";
        };
    }
}