package com.jack.bytejudge.problem.publication.domain;

/**
 * The publish gate refused the request. It carries the same echo the validation conflict does —
 * current revision and current fingerprint — so the client can re-read the draft and re-validate
 * without guessing, plus the failing clause so the message is specific.
 */
public final class PublishGateException extends RuntimeException {
    private final PublicationGateReason reason;
    private final long currentRevision;
    private final String currentContentDigest;

    public PublishGateException(PublicationGateReason reason, long currentRevision,
                                String currentContentDigest) {
        super(messageFor(reason), null, false, false);
        this.reason = reason;
        this.currentRevision = currentRevision;
        this.currentContentDigest = currentContentDigest;
    }

    public PublicationGateReason reason() {
        return reason;
    }

    public long currentRevision() {
        return currentRevision;
    }

    public String currentContentDigest() {
        return currentContentDigest;
    }

    private static String messageFor(PublicationGateReason reason) {
        return switch (reason) {
            case REVISION_CHANGED -> "The draft revision changed; reload the draft before publishing.";
            case CONTENT_CHANGED ->
                    "The draft content changed after the validation passed; re-validate before publishing.";
            case ENVIRONMENT_MISMATCH ->
                    "The passed validation used another language or environment; re-validate before publishing.";
            case VALIDATION_NOT_PASSED ->
                    "The current draft has no passed validation; validate it before publishing.";
            case ALREADY_PUBLISHED ->
                    "The problem is already published; withdraw it before publishing again.";
        };
    }
}
