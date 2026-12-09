package com.jack.bytejudge.problem.publication.domain.model;

/**
 * Whether a version row can still be served from its own frozen content.
 *
 * <p>{@code CAPTURED} means the publish transaction wrote the snapshot in the same commit as the
 * version row, so the version is readable forever.
 *
 * <p>{@code UNRECOVERABLE} marks rows published before the snapshot existed (pre-V9). Their
 * material is gone: rebuilding it from the current draft would only be correct while the draft is
 * provably unchanged, and the only proof is recomputing the fingerprint — which needs the very
 * rows that are missing. Fabricating a snapshot would make the read path serve content that was
 * never validated under that version, so the migration marks these rows instead and the read path
 * refuses them with an explicit reason. {@code CAPTURED} is never introduced for such a row later:
 * the window in which the draft still matched cannot be observed from the database, so guessing
 * would be indistinguishable from being right for exactly the cases that matter.
 */
public enum SnapshotState {
    CAPTURED,
    UNRECOVERABLE;

    public static SnapshotState parse(String raw) {
        if (raw == null) {
            return UNRECOVERABLE;
        }
        for (SnapshotState state : values()) {
            if (state.name().equals(raw)) {
                return state;
            }
        }
        throw new IllegalArgumentException("Unknown snapshot state: " + raw);
    }
}