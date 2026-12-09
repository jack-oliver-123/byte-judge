-- Append-only management audit. reason carries free-form UTF-8 operator text for PHONE_REVEAL
-- and stays NULL for status changes; no API in this slice updates or deletes these rows.
CREATE TABLE admin_user_audit (
    id BIGINT NOT NULL,
    operatorId BIGINT NOT NULL,
    targetId BIGINT NOT NULL,
    event VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    outcome VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason TEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
    requestId VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    occurredAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    KEY ix_admin_user_audit_target_time (targetId, occurredAt),
    CONSTRAINT ck_admin_user_audit_event CHECK (event IN ('DISABLE', 'ENABLE', 'PHONE_REVEAL')),
    CONSTRAINT ck_admin_user_audit_outcome CHECK (outcome IN ('SUCCESS', 'REJECTED'))
) ENGINE = InnoDB;
