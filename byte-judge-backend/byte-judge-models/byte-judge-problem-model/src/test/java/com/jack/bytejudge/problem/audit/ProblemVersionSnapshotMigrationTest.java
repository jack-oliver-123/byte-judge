package com.jack.bytejudge.problem.audit;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V9 is an incremental upgrade over a database that already holds published versions: the snapshot
 * tables arrive empty and every pre-V9 version is explicitly marked unreadable instead of being
 * backfilled from the (possibly edited) draft.
 *
 * <p>Only a real MySQL proves the things this slice leans on: that the CHECK/FK/unique keys accept
 * exactly one snapshot shape, that a legacy version row keeps its identity while becoming
 * explicitly unreadable, and that withdrawal still works (it moves {@code problem_version}, never
 * the snapshot). Snapshot immutability itself is held by the write path — see
 * {@code ProblemVersionSnapshotImmutabilityTest} for why the schema does not carry triggers.
 */
class ProblemVersionSnapshotMigrationTest {
    private static final String DIGEST = "a".repeat(64);
    private static final String PROGRAM_DIGEST = "c".repeat(64);

    @Test
    void v9AddsImmutableSnapshotTablesAndMarksLegacyVersionsUnreadable() throws SQLException {
        try (var database = new MySQLContainer(DockerImageName.parse("mysql:8.4.13"))) {
            database.start();
            var v8 = migration(database, "8");
            assertThat(v8.migrate().migrationsExecuted).isEqualTo(8);
            assertThat(v8.info().current().getVersion().getVersion()).isEqualTo("8");

            try (var connection = DriverManager.getConnection(database.getJdbcUrl(),
                    database.getUsername(), database.getPassword());
                 var statement = connection.createStatement()) {
                assertThat(statement.executeUpdate("""
                        INSERT INTO problem (id, problemNo, currentDraftId, status, everPublished,
                            createdById, createdAt, updatedAt, isDelete)
                        VALUES (31, 1000, 41, 'DRAFT', 0, 21, '2026-12-06 10:00:00.123',
                                '2026-12-06 10:00:00.123', 0)
                        """)).isEqualTo(1);
                assertThat(statement.executeUpdate("""
                        INSERT INTO problem_draft (id, problemId, revision, title, statement, tags,
                            difficulty, timeLimitCpuMs, timeLimitWallMs, memoryLimitMiB,
                            createdById, updatedById, createdAt, updatedAt, isDelete)
                        VALUES (41, 31, 7, 'legacy title', 'legacy statement', '["legacy"]',
                                'EASY', 1000, 2000, 256, 21, 21,
                                '2026-12-06 10:00:00.123', '2026-12-06 10:00:00.123', 0)
                        """)).isEqualTo(1);
                // A version published by V8: identity only, no snapshot material of any kind.
                assertThat(statement.executeUpdate(versionSql(51, 1))).isEqualTo(1);
                assertThat(statement.executeUpdate("""
                        UPDATE problem SET status = 'PUBLISHED', everPublished = 1, currentVersionId = 51
                        WHERE id = 31
                        """)).isEqualTo(1);
            }

            var v9 = migration(database, "9");
            assertThat(v9.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(v9.info().current().getVersion().getVersion()).isEqualTo("9");
            v9.validate();

            try (var connection = DriverManager.getConnection(database.getJdbcUrl(),
                    database.getUsername(), database.getPassword());
                 var statement = connection.createStatement()) {
                // The pre-V9 version survives untouched and is marked, not guessed at.
                try (var row = statement.executeQuery("""
                        SELECT status, snapshotState, draftRevision FROM problem_version WHERE id = 51
                        """)) {
                    assertThat(row.next()).isTrue();
                    assertThat(row.getString("status")).isEqualTo("PUBLISHED");
                    assertThat(row.getString("snapshotState")).isEqualTo("UNRECOVERABLE");
                    assertThat(row.getLong("draftRevision")).isEqualTo(7);
                }
                try (var row = statement.executeQuery(
                        "SELECT COUNT(*) FROM problem_version_snapshot")) {
                    assertThat(row.next()).isTrue();
                    assertThat(row.getLong(1)).isZero();
                }

                // Withdrawal is still possible: immutability covers the snapshot, not the lifecycle.
                assertThat(statement.executeUpdate("""
                        UPDATE problem_version
                        SET status = 'WITHDRAWN', withdrawnById = 21,
                            withdrawnAt = '2026-12-06 12:00:00.123'
                        WHERE id = 51
                        """)).isEqualTo(1);

                // A version inserted after V9 defaults to CAPTURED, so new rows are readable unless
                // the writer explicitly says otherwise.
                assertThat(statement.executeUpdate(versionSql(52, 2))).isEqualTo(1);
                try (var row = statement.executeQuery(
                        "SELECT snapshotState FROM problem_version WHERE id = 52")) {
                    assertThat(row.next()).isTrue();
                    assertThat(row.getString("snapshotState")).isEqualTo("CAPTURED");
                }
                assertCheckViolation(statement, """
                        UPDATE problem_version SET snapshotState = 'BACKFILLED' WHERE id = 52
                        """, "ck_problem_version_snapshot_state");

                assertThat(statement.executeUpdate(snapshotSql(52))).isEqualTo(1);
                assertThat(statement.executeUpdate(artifactSql(52, 61, "SAMPLE_INPUT", 1, 0))
                ).isEqualTo(1);
                assertThat(statement.executeUpdate(programSql(52, 71, "JAVA_21"))).isEqualTo(1);

                assertSnapshotConstraints(statement);
            }
        }
    }

    /** The snapshot accepts exactly the values a real publish could produce. */
    private static void assertSnapshotConstraints(java.sql.Statement statement)
            throws SQLException {
        // One snapshot per version, one entry per test-point slot, one program per language.
        assertDuplicateKey(statement, snapshotSql(52), "PRIMARY");
        assertDuplicateKey(statement, artifactSql(52, 62, "SAMPLE_INPUT", 1, 0), "PRIMARY");
        assertDuplicateKey(statement, programSql(52, 72, "JAVA_21"), "PRIMARY");

        // A snapshot must belong to an existing version.
        assertForeignKey(statement, snapshotSql(99));
        assertForeignKey(statement, artifactSql(99, 63, "SAMPLE_INPUT", 1, 0));
        assertForeignKey(statement, programSql(99, 73, "JAVA_21"));

        assertCheckViolation(statement, """
                INSERT INTO problem_version_snapshot
                    (versionId, problemId, draftId, draftRevision, title, tags, language,
                     environmentId, contentDigest)
                VALUES (53, 31, 41, 7, 'x', '[]', 'JAVA_8', 'java-21-local', '%s')
                """.formatted(DIGEST), "ck_problem_version_snapshot_language");
        assertCheckViolation(statement, """
                INSERT INTO problem_version_snapshot
                    (versionId, problemId, draftId, draftRevision, title, tags, language,
                     environmentId, contentDigest)
                VALUES (54, 31, 41, 7, 'x', '[]', 'JAVA_21', 'java-21-local', 'not-a-digest')
                """, "ck_problem_version_snapshot_digest");
        assertCheckViolation(statement, """
                INSERT INTO problem_version_snapshot
                    (versionId, problemId, draftId, draftRevision, title, tags, difficulty,
                     language, environmentId, contentDigest)
                VALUES (55, 31, 41, 7, 'x', '[]', 'TRIVIAL', 'JAVA_21', 'java-21-local', '%s')
                """.formatted(DIGEST), "ck_problem_version_snapshot_difficulty");
        assertCheckViolation(statement, """
                INSERT INTO problem_version_snapshot
                    (versionId, problemId, draftId, draftRevision, title, tags, timeLimitCpuMs,
                     language, environmentId, contentDigest)
                VALUES (56, 31, 41, 7, 'x', '[]', 99999, 'JAVA_21', 'java-21-local', '%s')
                """.formatted(DIGEST), "ck_problem_version_snapshot_limits");
        assertCheckViolation(statement, """
                INSERT INTO problem_version_snapshot
                    (versionId, problemId, draftId, draftRevision, title, tags, language,
                     environmentId, contentDigest)
                VALUES (57, 31, 41, 7, 'x', '{"tag": 1}', 'JAVA_21', 'java-21-local', '%s')
                """.formatted(DIGEST), "ck_problem_version_snapshot_tags");
        assertCheckViolation(statement, artifactSql(52, 64, "PROGRAM", 1, 0),
                "ck_problem_version_artifact_kind");
        assertCheckViolation(statement, artifactSql(52, 65, "SAMPLE_INPUT", 0, 0),
                "ck_problem_version_artifact_caseOrder");

        // One program row per version and language, so the program CHECKs need their own version.
        assertThat(statement.executeUpdate(withdrawnVersionSql(53, 3))).isEqualTo(1);
        assertThat(statement.executeUpdate(snapshotSql(53))).isEqualTo(1);
        assertCheckViolation(statement, """
                INSERT INTO problem_version_program
                    (versionId, programId, language, contentDigest, byteSize, fileName)
                VALUES (53, 74, 'JAVA_21', '%s', 0, 'Validation.java')
                """.formatted(PROGRAM_DIGEST), "ck_problem_version_program_size");
        // 'z' escapes [0-9a-f]; 'd' would not, since it is a legitimate hex digit.
        assertCheckViolation(statement, """
                INSERT INTO problem_version_program
                    (versionId, programId, language, contentDigest, byteSize, fileName)
                VALUES (53, 75, 'JAVA_21', '%s', 12, 'Validation.java')
                """.formatted("z".repeat(64)), "ck_problem_version_program_digest");
    }

    private static Flyway migration(MySQLContainer database, String target) {
        return Flyway.configure()
                .dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword())
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }

    private static String versionSql(long id, int versionNo) {
        return """
                INSERT INTO problem_version
                    (id, problemId, versionNo, draftId, draftRevision, contentDigest, language,
                     environmentId, validationRoundId, status, publishedById, publishedAt)
                VALUES (%d, 31, %d, 41, 7, '%s', 'JAVA_21', 'java-21-local', %d, 'PUBLISHED', 21,
                        '2026-12-06 10:00:00.123')
                """.formatted(id, versionNo, DIGEST, 60 + id);
    }

    /** A withdrawn version: the served slot is already taken, and history rows stay insertable. */
    private static String withdrawnVersionSql(long id, int versionNo) {
        return """
                INSERT INTO problem_version
                    (id, problemId, versionNo, draftId, draftRevision, contentDigest, language,
                     environmentId, validationRoundId, status, publishedById, publishedAt,
                     withdrawnById, withdrawnAt)
                VALUES (%d, 31, %d, 41, 7, '%s', 'JAVA_21', 'java-21-local', %d, 'WITHDRAWN', 21,
                        '2026-12-06 10:00:00.123', 21, '2026-12-06 11:00:00.123')
                """.formatted(id, versionNo, DIGEST, 60 + id);
    }

    private static String snapshotSql(long versionId) {
        return """
                INSERT INTO problem_version_snapshot
                    (versionId, problemId, draftId, draftRevision, title, statement,
                     inputDescription, outputDescription, difficulty, tags, timeLimitCpuMs,
                     timeLimitWallMs, memoryLimitMiB, language, environmentId, contentDigest)
                VALUES (%d, 31, 41, 7, 'legacy title', 'legacy statement', 'input', 'output',
                        'EASY', '["legacy"]', 1000, 2000, 256, 'JAVA_21', 'java-21-local', '%s')
                """.formatted(versionId, DIGEST);
    }

    private static String artifactSql(long versionId, long artifactId, String kind, int caseOrder,
                                      int displayOrder) {
        return """
                INSERT INTO problem_version_artifact
                    (versionId, artifactId, kind, caseOrder, displayOrder, contentDigest, byteSize,
                     fileName)
                VALUES (%d, %d, '%s', %d, %d, '%s', 4, 'case.txt')
                """.formatted(versionId, artifactId, kind, caseOrder, displayOrder,
                "b".repeat(64));
    }

    private static String programSql(long versionId, long programId, String language) {
        return """
                INSERT INTO problem_version_program
                    (versionId, programId, language, contentDigest, byteSize, fileName)
                VALUES (%d, %d, '%s', '%s', 12, 'Validation.java')
                """.formatted(versionId, programId, language, PROGRAM_DIGEST);
    }

    private static void assertCheckViolation(java.sql.Statement statement, String sql,
                                             String constraint) {
        assertThatThrownBy(() -> statement.executeUpdate(sql))
                .as("check violation of %s", constraint)
                .isInstanceOfSatisfying(SQLException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(3819);
                    assertThat(error.getMessage()).contains(constraint);
                });
    }

    private static void assertDuplicateKey(java.sql.Statement statement, String sql, String key) {
        assertThatThrownBy(() -> statement.executeUpdate(sql))
                .as("duplicate key of %s", key)
                .isInstanceOfSatisfying(SQLException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(1062);
                    assertThat(error.getMessage()).contains(key);
                });
    }

    private static void assertForeignKey(java.sql.Statement statement, String sql) {
        assertThatThrownBy(() -> statement.executeUpdate(sql))
                .as("foreign key of %s", sql)
                .isInstanceOfSatisfying(SQLException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(1452));
    }
}
