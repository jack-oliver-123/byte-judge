package com.jack.bytejudge.problem.publication.domain;

/**
 * Which clause of the publish gate refused the request (spec 004 D5). All of them answer with the
 * same frozen code, {@code 40910 VERSION_CONFLICT}, because every one of them means "the draft you
 * are looking at is no longer what the server holds"; the reason tells the administrator which
 * refresh is needed instead of collapsing the three comparisons into one message.
 */
public enum PublicationGateReason {
    /** The revision the administrator confirmed is not the current revision. */
    REVISION_CHANGED,
    /** A pass exists for this revision under the same environment, but for different content. */
    CONTENT_CHANGED,
    /**
     * A pass exists for this revision, but under another language or environment. Checked before
     * {@link #CONTENT_CHANGED} because the fingerprint covers the environment pair as well.
     */
    ENVIRONMENT_MISMATCH,
    /** No PASSED round exists for the current revision: never verified, failed or invalidated. */
    VALIDATION_NOT_PASSED,
    /** The problem is already being served; publishing again requires a withdrawal first. */
    ALREADY_PUBLISHED
}
