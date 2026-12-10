-- FR-06/08/09/10/19: durable submission, round and independent-run records. Every row carries
-- its owning userId from the session; the service never trusts a client-supplied identity.
CREATE TABLE submission (
    id BIGINT NOT NULL,
    userId BIGINT NOT NULL,
    problemId BIGINT NOT NULL,
    readVersionId BIGINT NOT NULL,
    environmentId VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    language VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sourceCode MEDIUMTEXT NOT NULL,
    requestKey VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payloadDigest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    scenario VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PRACTICE',
    contestId BIGINT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'WAITING',
    effectiveVerdict VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    createdAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    updatedAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_submission_request (userId, requestKey),
    KEY ix_submission_user_time (userId, createdAt DESC, id DESC),
    CONSTRAINT ck_submission_language CHECK (language = 'JAVA_21'),
    CONSTRAINT ck_submission_scenario CHECK (scenario IN ('PRACTICE', 'CONTEST', 'AFTER_CONTEST')),
    CONSTRAINT ck_submission_status CHECK (status IN ('WAITING', 'RUNNING', 'FINISHED'))
) ENGINE = InnoDB;

CREATE TABLE submission_round (
    id BIGINT NOT NULL,
    submissionId BIGINT NOT NULL,
    roundNo INT NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    verdict VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    diagnostics TEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
    createdAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_submission_round (submissionId, roundNo),
    CONSTRAINT ck_submission_round_status CHECK (status IN ('WAITING', 'RUNNING', 'FINISHED'))
) ENGINE = InnoDB;

CREATE TABLE user_run (
    id BIGINT NOT NULL,
    userId BIGINT NOT NULL,
    problemId BIGINT NOT NULL,
    sourceCode MEDIUMTEXT NOT NULL,
    customInput MEDIUMTEXT NULL,
    requestKey VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payloadDigest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'WAITING',
    verdict VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
    stdout MEDIUMTEXT NULL,
    stderr MEDIUMTEXT NULL,
    stdoutTruncated TINYINT(1) NOT NULL DEFAULT 0,
    stderrTruncated TINYINT(1) NOT NULL DEFAULT 0,
    createdAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    expiresAt DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_run_request (userId, requestKey),
    KEY ix_user_run_user_time (userId, createdAt DESC, id DESC),
    CONSTRAINT ck_user_run_status CHECK (status IN ('WAITING', 'RUNNING', 'FINISHED')),
    CONSTRAINT ck_user_run_verdict CHECK (verdict IS NULL OR verdict IN (
        'RUN_COMPLETED', 'COMPILE_ERROR', 'RUNTIME_ERROR', 'RESOURCE_LIMIT', 'SYSTEM_ERROR'))
) ENGINE = InnoDB;
