-- FR-03/04/09: bind a formal submission to the version whose frozen material was actually
-- executed, and record the trusted contest context from the admission gate. Existing rows keep
-- NULL: their readVersionId came from an untrusted client and cannot be retroactively verified.
ALTER TABLE submission
    ADD COLUMN contestId BIGINT NULL AFTER scenario,
    ADD COLUMN verifiedVersionId BIGINT NULL AFTER contestId,
    ADD COLUMN verifiedEnvironmentId VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL
        AFTER verifiedVersionId;

ALTER TABLE submission
    ADD KEY ix_submission_user_history (userId, language, status, effectiveVerdict, scenario,
        contestId, createdAt DESC, id DESC),
    ADD KEY ix_submission_user_problem (userId, problemId, createdAt DESC, id DESC);
