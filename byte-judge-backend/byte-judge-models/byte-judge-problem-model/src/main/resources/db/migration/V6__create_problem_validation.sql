-- Publish validation (spec 004): a validation round freezes the draft revision, the aggregate
-- content digest and the language/environment pair. A later draft write invalidates every active
-- round for that draft; a result write-back only promotes a round when revision, digest and the
-- language/environment identifier all still match the frozen snapshot.
--
-- Table names follow the snake_case convention of V1-V5. roundNo is the per-key repeat counter:
-- the same frozen content may be validated several times, and the unique key addresses each run.

ALTER TABLE problem_audit DROP CHECK ck_problem_audit_event;

ALTER TABLE problem_audit ADD CONSTRAINT ck_problem_audit_event CHECK (event IN (
    'PROBLEM_CREATE', 'PROBLEM_UPDATE', 'PROBLEM_DELETE', 'ADMIN_ACCESS', 'ARTIFACT_UPLOAD',
    'ARTIFACT_REPLACE', 'ARTIFACT_DELETE', 'ARTIFACT_ORDER',
    'VALIDATION_START', 'VALIDATION_PASS', 'VALIDATION_FAIL', 'VALIDATION_INVALIDATE',
    'VALIDATION_RESULT_REJECTED'));

CREATE TABLE problem_validation_round (
    id BIGINT NOT NULL,
    problemId BIGINT NOT NULL,
    draftId BIGINT NOT NULL,
    draftRevision BIGINT NOT NULL,
    contentDigest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    language VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    environmentId VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    roundNo INT NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    startedAt DATETIME(3) NULL,
    finishedAt DATETIME(3) NULL,
    resultSummary VARCHAR(512) NULL,
    failureReason VARCHAR(256) NULL,
    createdById BIGINT NOT NULL,
    createdAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    updatedById BIGINT NOT NULL,
    updatedAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_problem_validation_round_key
        (draftId, draftRevision, contentDigest, language, environmentId, roundNo),
    KEY ix_problem_validation_round_problem (problemId, status, startedAt),
    CONSTRAINT ck_problem_validation_round_status CHECK (status IN
        ('RUNNING', 'PASSED', 'FAILED', 'INVALIDATED')),
    CONSTRAINT ck_problem_validation_round_language CHECK (language = 'JAVA_21'),
    CONSTRAINT ck_problem_validation_round_digest
        CHECK (REGEXP_LIKE(contentDigest, '^[0-9a-f]{64}$', 'c')),
    CONSTRAINT ck_problem_validation_round_no CHECK (roundNo >= 1)
) ENGINE = InnoDB;

CREATE TABLE problem_validation_case_result (
    id BIGINT NOT NULL,
    roundId BIGINT NOT NULL,
    caseNo INT NOT NULL,
    kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    caseOrder INT NOT NULL,
    displayOrder INT NOT NULL DEFAULT 0,
    artifactDigest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    verdict VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    evidenceSummary VARCHAR(512) NULL,
    failureReason VARCHAR(256) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_problem_validation_case_result_round (roundId, caseNo),
    CONSTRAINT ck_problem_validation_case_result_kind CHECK (kind IN
        ('SAMPLE_INPUT', 'SAMPLE_OUTPUT', 'HIDDEN_INPUT', 'HIDDEN_OUTPUT')),
    CONSTRAINT ck_problem_validation_case_result_verdict CHECK (verdict IS NULL OR verdict IN
        ('AC', 'WA', 'CE', 'TLE', 'MLE', 'OLE', 'RE', 'SE')),
    CONSTRAINT ck_problem_validation_case_result_digest
        CHECK (REGEXP_LIKE(artifactDigest, '^[0-9a-f]{64}$', 'c')),
    CONSTRAINT ck_problem_validation_case_result_no CHECK (caseNo >= 1)
) ENGINE = InnoDB;
