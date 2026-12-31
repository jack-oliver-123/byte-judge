-- FR-18/20/21/22/23, BR-10/11/12, DR-08/09, IR-09/11: private contest schedule, frozen problem
-- versions and order, registrations, authoritative submission projection, ACM standings and a
-- durable notification outbox. All times are UTC DATETIME(3), consistent with the other owners.
CREATE TABLE contest (
    id BIGINT NOT NULL,
    name VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
    description MEDIUMTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
    startAt DATETIME(3) NOT NULL,
    endAt DATETIME(3) NOT NULL,
    publishStatus VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'DRAFT',
    configRevision BIGINT NOT NULL DEFAULT 1,
    registrationCount BIGINT NOT NULL DEFAULT 0,
    settlementStatus VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'UNSETTLED',
    settlementRevision BIGINT NOT NULL DEFAULT 1,
    settledResultRevision BIGINT NOT NULL DEFAULT 0,
    rankRevision BIGINT NOT NULL DEFAULT 0,
    settledAt DATETIME(3) NULL,
    createdAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    updatedAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    KEY ix_contest_publish_start (publishStatus, startAt, id),
    KEY ix_contest_publish_end (publishStatus, endAt, id),
    CONSTRAINT ck_contest_publish_status CHECK (publishStatus IN ('DRAFT', 'PUBLISHED', 'WITHDRAWN', 'DELETED')),
    CONSTRAINT ck_contest_settlement_status CHECK (settlementStatus IN ('UNSETTLED', 'SETTLING', 'SETTLED', 'CORRECTING')),
    CONSTRAINT ck_contest_schedule CHECK (startAt < endAt),
    CONSTRAINT ck_contest_revisions CHECK (configRevision >= 1 AND settlementRevision >= 1 AND rankRevision >= 0)
) ENGINE = InnoDB;

-- Frozen ordered private contest problems. Each row is written once by the controlled publication
-- source and never updated or deleted: the statement/samples are private before start, and the
-- hidden material is only read by the internal submission execution contract.
CREATE TABLE contest_problem (
    id BIGINT NOT NULL,
    contestId BIGINT NOT NULL,
    position INT NOT NULL,
    problemId BIGINT NOT NULL,
    versionId BIGINT NOT NULL,
    problemNo INT NOT NULL,
    versionNo INT NOT NULL,
    title VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
    difficulty VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    tagsJson JSON NULL,
    statement MEDIUMTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
    inputDescription MEDIUMTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
    outputDescription MEDIUMTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
    timeLimitCpuMs INT NULL,
    timeLimitWallMs INT NULL,
    memoryLimitMiB INT NULL,
    language VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    environmentId VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    samplesJson JSON NULL,
    materialJson MEDIUMTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
    contentDigest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    createdAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_contest_problem_position (contestId, position),
    UNIQUE KEY uk_contest_problem_version (contestId, versionId),
    UNIQUE KEY uk_contest_problem_identity (problemId, versionId),
    CONSTRAINT fk_contest_problem_contest FOREIGN KEY (contestId) REFERENCES contest (id),
    CONSTRAINT ck_contest_problem_position CHECK (position BETWEEN 1 AND 20),
    CONSTRAINT ck_contest_problem_language CHECK (language = 'JAVA_21'),
    CONSTRAINT ck_contest_problem_digest CHECK (REGEXP_LIKE(contentDigest, '^[0-9a-f]{64}$', 'c'))
) ENGINE = InnoDB;

CREATE TABLE registration (
    id BIGINT NOT NULL,
    contestId BIGINT NOT NULL,
    userId BIGINT NOT NULL,
    revision BIGINT NOT NULL DEFAULT 1,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'CONFIRMED',
    createdAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_registration_contest_user (contestId, userId),
    KEY ix_registration_user_contest (userId, contestId),
    CONSTRAINT fk_registration_contest FOREIGN KEY (contestId) REFERENCES contest (id),
    CONSTRAINT ck_registration_status CHECK (status = 'CONFIRMED'),
    CONSTRAINT ck_registration_revision CHECK (revision >= 1)
) ENGINE = InnoDB;

-- Authoritative projection of accepted CONTEST submissions, keyed by submissionId + resultRevision.
CREATE TABLE contest_submission_projection (
    id BIGINT NOT NULL,
    contestId BIGINT NOT NULL,
    submissionId BIGINT NOT NULL,
    userId BIGINT NOT NULL,
    problemId BIGINT NOT NULL,
    position INT NOT NULL,
    acceptedAt DATETIME(3) NOT NULL,
    scenario VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    effectiveVerdict VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    verifiedVersionId BIGINT NOT NULL,
    resultRevision BIGINT NOT NULL DEFAULT 1,
    updatedAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_contest_submission (contestId, submissionId),
    KEY ix_contest_submission_user (contestId, userId, acceptedAt, submissionId),
    CONSTRAINT fk_contest_submission_contest FOREIGN KEY (contestId) REFERENCES contest (id),
    CONSTRAINT ck_contest_submission_scenario CHECK (scenario = 'CONTEST')
) ENGINE = InnoDB;

CREATE TABLE contest_standing (
    id BIGINT NOT NULL,
    contestId BIGINT NOT NULL,
    userId BIGINT NOT NULL,
    solved INT NOT NULL,
    penalty BIGINT NOT NULL,
    lastAcMs BIGINT NOT NULL,
    perProblemJson MEDIUMTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
    revision BIGINT NOT NULL,
    updatedAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_contest_standing_user (contestId, userId),
    KEY ix_contest_standing_rank (contestId, solved DESC, penalty ASC, lastAcMs ASC, userId ASC),
    CONSTRAINT fk_contest_standing_contest FOREIGN KEY (contestId) REFERENCES contest (id)
) ENGINE = InnoDB;

-- Durable notification outbox. The unique key is also the delivery dedup identity and is never
-- deleted; user-service tombstones prevent a replay from resurrecting a deleted message.
CREATE TABLE contest_outbox (
    id BIGINT NOT NULL,
    eventType VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    recipientId BIGINT NOT NULL,
    contestId BIGINT NOT NULL,
    objectRevision BIGINT NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    attempts INT NOT NULL DEFAULT 0,
    nextAttemptAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    createdAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    sentAt DATETIME(3) NULL,
    lastError VARCHAR(200) CHARACTER SET ascii COLLATE ascii_bin NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_contest_outbox_event (recipientId, eventType, contestId, objectRevision),
    KEY ix_contest_outbox_pending (status, nextAttemptAt, id),
    CONSTRAINT fk_contest_outbox_contest FOREIGN KEY (contestId) REFERENCES contest (id),
    CONSTRAINT ck_contest_outbox_event CHECK (eventType IN (
        'REGISTERED', 'RESCHEDULED', 'CANCELLED', 'SETTLED', 'REJUDGED')),
    CONSTRAINT ck_contest_outbox_status CHECK (status IN ('PENDING', 'SENT', 'FAILED'))
) ENGINE = InnoDB;

-- Fixture publication audit: who created/changed a contest through the controlled internal source.
CREATE TABLE contest_fixture_audit (
    id BIGINT NOT NULL,
    contestId BIGINT NOT NULL,
    action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    createdAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    KEY ix_contest_fixture_audit_contest (contestId, createdAt DESC),
    CONSTRAINT ck_contest_fixture_audit_action CHECK (action IN ('PUBLISH', 'RESCHEDULE', 'CANCEL'))
) ENGINE = InnoDB;
