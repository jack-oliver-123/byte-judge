package com.jack.bytejudge.problem.validation.interfaces.http.vo;

/** Error data for an expectedRevision conflict; mirrors the publish-gate comparison fields. */
public record ValidationConflictView(long currentRevision, String currentContentDigest) {
}
