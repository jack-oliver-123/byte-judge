-- FR-12 requires one validation program per enabled language of every draft: the program is what
-- verifies all test points, so it is a draft asset in its own right, not a test-data artifact kind
-- (a kind is frozen to the SAMPLE/HIDDEN input-output grid and would let a program occupy a
-- test-case slot) and not a draft text column (the body is a file with a byte bound, a digest and
-- a display name, exactly like a test-data file).
--
-- Slot semantics: (draftId, language) identifies one program. A second upload to a filled slot is
-- rejected explicitly and never replaces silently; the replacement path is its own audited event.
-- The row carries no isDelete column because the slot is either filled or empty: deleting the
-- program removes the row, which releases the slot, as problem_artifact already does.
--
-- Foreign keys follow V1-V6, which declare none: the draft identifier is validated by the draft
-- row lock every writer takes before it mutates the row, and the problem owner is reached through
-- the draft. byteSize starts at 1 because an empty file is not a program, and it keeps the same
-- 1 MiB single-file bound as one test-data file. Java 21 is the only enabled language in V1.
ALTER TABLE problem_audit DROP CHECK ck_problem_audit_event;

ALTER TABLE problem_audit ADD CONSTRAINT ck_problem_audit_event CHECK (event IN (
    'PROBLEM_CREATE', 'PROBLEM_UPDATE', 'PROBLEM_DELETE', 'ADMIN_ACCESS', 'ARTIFACT_UPLOAD',
    'ARTIFACT_REPLACE', 'ARTIFACT_DELETE', 'ARTIFACT_ORDER',
    'VALIDATION_START', 'VALIDATION_PASS', 'VALIDATION_FAIL', 'VALIDATION_INVALIDATE',
    'VALIDATION_RESULT_REJECTED', 'PROGRAM_UPLOAD', 'PROGRAM_REPLACE', 'PROGRAM_DELETE'));

CREATE TABLE problem_draft_program (
    id BIGINT NOT NULL,
    draftId BIGINT NOT NULL,
    language VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    contentDigest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    byteSize BIGINT NOT NULL,
    fileName VARCHAR(255) NOT NULL,
    createdById BIGINT NOT NULL,
    createdAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    updatedById BIGINT NOT NULL,
    updatedAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_problem_draft_program_slot (draftId, language),
    CONSTRAINT ck_problem_draft_program_language CHECK (language = 'JAVA_21'),
    CONSTRAINT ck_problem_draft_program_size CHECK (byteSize >= 1 AND byteSize <= 1048576),
    CONSTRAINT ck_problem_draft_program_digest
        CHECK (REGEXP_LIKE(contentDigest, '^[0-9a-f]{64}$', 'c'))
) ENGINE = InnoDB;
