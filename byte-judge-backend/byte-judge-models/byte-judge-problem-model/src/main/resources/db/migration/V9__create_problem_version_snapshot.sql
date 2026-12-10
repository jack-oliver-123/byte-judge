-- FR-11 "旧发布版本继续服务": a published version must be able to serve the content it was proven
-- against, not whatever the draft happens to contain today.
--
-- V8 froze *which* content was published (draftRevision + contentDigest + language +
-- environmentId + validationRoundId). That proves a publication happened; it cannot rebuild the
-- publication. Once the draft is edited again, problem_draft / problem_artifact /
-- problem_draft_program describe something else, and the version row alone is unreadable.
--
-- V9 adds the missing material as three immutable tables:
--   problem_version_snapshot  one row per version: the draft text fields + language/environment
--   problem_version_artifact  the test-point list, ordered by (kind, caseOrder, displayOrder)
--   problem_version_program   the validation-program list, one row per language
--
-- Bytes are deliberately NOT copied. Test data and programs already live on the content-addressed
-- volume (objects/<ab>/<cd>/<digest>), so a snapshot row keeps only the digest, the size and the
-- display name. The bytes stay addressable through the digest, the snapshot does not grow with
-- file size, and a file shared by several versions is stored once.
--
-- artifactId and programId are stored even though they are "row identity" and not content: the
-- frozen fingerprint (spec 004 D2.3) includes the artifact row identifier, so a snapshot that
-- dropped it could not rebuild the digest it is supposed to prove. See
-- ValidationContentDigest for the exact canonical document.

-- Explicit readability state on the version row.
--
-- Versions published before V9 have no snapshot and cannot get a truthful one: rebuilding it from
-- the current draft is only correct when the draft is provably unchanged, and the only proof is
-- recomputing the fingerprint, which SQL cannot do. Rather than fabricate content (and thereby
-- serve bytes that were never validated), those rows are marked UNRECOVERABLE and the read path
-- refuses them with an explicit reason. The default is switched to CAPTURED afterwards so future
-- rows are readable by default; the publish transaction writes the value explicitly anyway.
ALTER TABLE problem_version
    ADD COLUMN snapshotState VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin
        NOT NULL DEFAULT 'UNRECOVERABLE' AFTER status;

ALTER TABLE problem_version
    ADD CONSTRAINT ck_problem_version_snapshot_state
        CHECK (snapshotState IN ('CAPTURED', 'UNRECOVERABLE'));

ALTER TABLE problem_version ALTER COLUMN snapshotState SET DEFAULT 'CAPTURED';

CREATE TABLE problem_version_snapshot (
    -- One snapshot per version; the version row owns it, so versionId is the primary key and a
    -- second snapshot for the same version is impossible rather than merely discouraged.
    versionId BIGINT NOT NULL,
    problemId BIGINT NOT NULL,
    draftId BIGINT NOT NULL,
    draftRevision BIGINT NOT NULL,
    title VARCHAR(400) NOT NULL,
    statement MEDIUMTEXT NULL,
    inputDescription MEDIUMTEXT NULL,
    outputDescription MEDIUMTEXT NULL,
    difficulty VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    tags JSON NOT NULL,
    timeLimitCpuMs INT NULL,
    timeLimitWallMs INT NULL,
    memoryLimitMiB INT NULL,
    language VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    environmentId VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    -- The fingerprint this snapshot must reproduce. Storing it on the snapshot (not only on the
    -- version) lets the read path compare "what the snapshot rebuilds" against "what was published"
    -- in one place, so a snapshot that lost a field fails loudly instead of serving partial content.
    contentDigest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    createdAt DATETIME(3) NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (versionId),
    KEY ix_problem_version_snapshot_problem (problemId),
    -- An orphan snapshot is meaningless and would never be read; the version row is inserted first
    -- in the publish transaction, so the reference is always satisfiable.
    CONSTRAINT fk_problem_version_snapshot_version
        FOREIGN KEY (versionId) REFERENCES problem_version (id),
    CONSTRAINT ck_problem_version_snapshot_digest
        CHECK (REGEXP_LIKE(contentDigest, '^[0-9a-f]{64}$', 'c')),
    CONSTRAINT ck_problem_version_snapshot_language CHECK (language = 'JAVA_21'),
    CONSTRAINT ck_problem_version_snapshot_difficulty
        CHECK (difficulty IS NULL OR difficulty IN ('EASY', 'MEDIUM', 'HARD')),
    CONSTRAINT ck_problem_version_snapshot_tags CHECK (JSON_TYPE(tags) = 'ARRAY'),
    -- Same ranges as problem_draft: a snapshot may not hold a draft the editor could not have
    -- produced, otherwise the read path would be the first place a bad value is noticed.
    CONSTRAINT ck_problem_version_snapshot_limits CHECK (
        (timeLimitCpuMs IS NULL OR timeLimitCpuMs BETWEEN 100 AND 10000)
        AND (timeLimitWallMs IS NULL OR timeLimitWallMs BETWEEN 100 AND 30000)
        AND (memoryLimitMiB IS NULL OR memoryLimitMiB BETWEEN 64 AND 2048))
) ENGINE = InnoDB;

CREATE TABLE problem_version_artifact (
    versionId BIGINT NOT NULL,
    -- Source manifest identity. Part of the frozen fingerprint, therefore part of the snapshot.
    artifactId BIGINT NOT NULL,
    kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    caseOrder INT NOT NULL,
    displayOrder INT NOT NULL,
    contentDigest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    byteSize BIGINT NOT NULL,
    -- Original upload name. Display metadata: excluded from the fingerprint, kept because the
    -- administrator needs to recognise the file when reading an old version back.
    fileName VARCHAR(255) NOT NULL,
    PRIMARY KEY (versionId, kind, caseOrder),
    CONSTRAINT fk_problem_version_artifact_snapshot
        FOREIGN KEY (versionId) REFERENCES problem_version_snapshot (versionId),
    CONSTRAINT ck_problem_version_artifact_kind
        CHECK (kind IN ('SAMPLE_INPUT', 'SAMPLE_OUTPUT', 'HIDDEN_INPUT', 'HIDDEN_OUTPUT')),
    CONSTRAINT ck_problem_version_artifact_size CHECK (byteSize >= 0 AND byteSize <= 1048576),
    CONSTRAINT ck_problem_version_artifact_digest
        CHECK (REGEXP_LIKE(contentDigest, '^[0-9a-f]{64}$', 'c')),
    CONSTRAINT ck_problem_version_artifact_caseOrder CHECK (caseOrder BETWEEN 1 AND 20),
    CONSTRAINT ck_problem_version_artifact_displayOrder CHECK (displayOrder BETWEEN 0 AND 10000)
) ENGINE = InnoDB;

CREATE TABLE problem_version_program (
    versionId BIGINT NOT NULL,
    -- Source program identity; excluded from the fingerprint (it describes content, not a row), but
    -- kept so the snapshot names the exact row it was taken from.
    programId BIGINT NOT NULL,
    language VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    contentDigest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    byteSize BIGINT NOT NULL,
    fileName VARCHAR(255) NOT NULL,
    PRIMARY KEY (versionId, language),
    CONSTRAINT fk_problem_version_program_snapshot
        FOREIGN KEY (versionId) REFERENCES problem_version_snapshot (versionId),
    CONSTRAINT ck_problem_version_program_language CHECK (language = 'JAVA_21'),
    CONSTRAINT ck_problem_version_program_size CHECK (byteSize >= 1 AND byteSize <= 1048576),
    CONSTRAINT ck_problem_version_program_digest
        CHECK (REGEXP_LIKE(contentDigest, '^[0-9a-f]{64}$', 'c'))
) ENGINE = InnoDB;

-- Immutability note. The snapshot is what an old version is served from, so a rewrite would change
-- published content and a delete would make a served version unreadable. The schema pins it down
-- with what it can (one snapshot per version, one row per slot, foreign keys to the snapshot, and
-- CHECKs that admit only values a real publish could produce), but it does NOT install
-- BEFORE UPDATE/DELETE triggers: with binary logging enabled (the MySQL 8 default) creating a
-- trigger requires SUPER or log_bin_trust_function_creators=1, and this service migrates as the
-- ordinary application account. A migration that fails on a stock server is worse than one that
-- relies on the write path, so immutability is held by:
--   * the port: ProblemVersionRepository exposes insertSnapshot + reads, no update and no delete;
--   * the adapter: ProblemVersionMapper has no UPDATE/DELETE statement for these three tables
--     (guarded by ProblemVersionSnapshotImmutabilityTest);
--   * deployment hardening, if a second line of defence is wanted: grant the application account
--     only INSERT/SELECT on the three tables, or enable log_bin_trust_function_creators and add
--     the triggers in a later migration.
-- Withdrawal is unaffected: it only moves problem_version, never the snapshot.
