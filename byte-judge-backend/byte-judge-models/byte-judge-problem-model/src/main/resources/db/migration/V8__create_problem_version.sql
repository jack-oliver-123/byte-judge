-- FR-11 publication: a published problem points at one immutable version, and a version is the
-- proof that a specific draft revision, content digest, language and environment passed validation
-- (spec 004 D5). The row binds those four facts plus the round that produced the proof; it is the
-- record the publish gate compares against and the record withdrawal keeps.
--
-- Withdrawal is a status change, not a delete (FR-11 / BR-08): the version row stays addressable
-- forever, so history survives both 下架 and the later logical delete of the problem. Only the
-- content binding is immutable -- the lifecycle columns (status, withdrawnAt) are what 下架 moves.
--
-- The draft text and the test-data bytes are deliberately NOT copied here: this slice freezes the
-- identity of what was published (revision + digest + environment) and leaves the snapshot
-- materialisation to the slice that serves old versions. That gap is recorded in the slice report.
ALTER TABLE problem_audit DROP CHECK ck_problem_audit_event;

ALTER TABLE problem_audit ADD CONSTRAINT ck_problem_audit_event CHECK (event IN (
    'PROBLEM_CREATE', 'PROBLEM_UPDATE', 'PROBLEM_DELETE', 'ADMIN_ACCESS', 'ARTIFACT_UPLOAD',
    'ARTIFACT_REPLACE', 'ARTIFACT_DELETE', 'ARTIFACT_ORDER',
    'VALIDATION_START', 'VALIDATION_PASS', 'VALIDATION_FAIL', 'VALIDATION_INVALIDATE',
    'VALIDATION_RESULT_REJECTED', 'PROGRAM_UPLOAD', 'PROGRAM_REPLACE', 'PROGRAM_DELETE',
    'PROBLEM_PUBLISH', 'PROBLEM_WITHDRAW'));

-- Publication states arrive here: PUBLISHED is the state of a problem whose current version is
-- being served; withdrawal returns the problem to DRAFT so it can be edited and re-published.
ALTER TABLE problem DROP CHECK ck_problem_status;

ALTER TABLE problem ADD CONSTRAINT ck_problem_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'DELETED'));

-- Publication pointer. Null means "nothing is being served"; a PUBLISHED problem must point at a
-- version, which is the invariant the publish transaction writes in one step.
ALTER TABLE problem ADD COLUMN currentVersionId BIGINT NULL AFTER currentDraftId;

ALTER TABLE problem ADD CONSTRAINT ck_problem_current_version
    CHECK (status <> 'PUBLISHED' OR currentVersionId IS NOT NULL);

CREATE TABLE problem_version (
    id BIGINT NOT NULL,
    problemId BIGINT NOT NULL,
    -- Monotonic per problem: 1, 2, 3 ... A withdrawn version keeps its number, so "版本 2" always
    -- means the same content and the number is never reused for different bytes.
    versionNo INT NOT NULL,
    draftId BIGINT NOT NULL,
    draftRevision BIGINT NOT NULL,
    contentDigest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    language VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    environmentId VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    -- The PASSED round that satisfied the gate. Not unique: withdrawing and re-publishing unchanged
    -- content reuses the same round and legitimately produces a second publication event.
    validationRoundId BIGINT NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    -- Generated so the database itself allows at most one served version per problem; withdrawn
    -- rows collapse to NULL and MySQL permits any number of NULLs in a unique key.
    publishedProblemId BIGINT GENERATED ALWAYS AS
        (IF(status = 'PUBLISHED', problemId, NULL)) STORED,
    publishedById BIGINT NOT NULL,
    publishedAt DATETIME(3) NOT NULL,
    withdrawnById BIGINT NULL,
    withdrawnAt DATETIME(3) NULL,
    createdAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    updatedAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_problem_version_no (problemId, versionNo),
    UNIQUE KEY uk_problem_version_published (publishedProblemId),
    KEY ix_problem_version_problem (problemId, status, publishedAt),
    CONSTRAINT ck_problem_version_no CHECK (versionNo >= 1),
    CONSTRAINT ck_problem_version_language CHECK (language = 'JAVA_21'),
    CONSTRAINT ck_problem_version_digest
        CHECK (REGEXP_LIKE(contentDigest, '^[0-9a-f]{64}$', 'c')),
    CONSTRAINT ck_problem_version_status CHECK (status IN ('PUBLISHED', 'WITHDRAWN')),
    CONSTRAINT ck_problem_version_withdrawal CHECK (
        (status = 'PUBLISHED' AND withdrawnById IS NULL AND withdrawnAt IS NULL)
        OR (status = 'WITHDRAWN' AND withdrawnById IS NOT NULL AND withdrawnAt IS NOT NULL))
) ENGINE = InnoDB;
