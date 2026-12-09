package com.jack.bytejudge.problem.audit;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V8 is an incremental upgrade: a database that already holds V1-V7 data must keep every row and
 * accept only the extended states. Only a full V1→V8 upgrade proves the CHECK rewrites on {@code
 * problem_audit} and {@code problem} do not disturb existing rows, so this test migrates to 7,
 * writes legacy rows, then applies 8 alone.
 */
class ProblemPublicationMigrationTest {
    private static final String DIGEST = "a".repeat(64);

    @Test
    void v8PreservesLegacyDataAndAcceptsOnlyTheExtendedStates() throws SQLException {
        try (var database = new MySQLContainer(DockerImageName.parse("mysql:8.4.13"))) {
            database.start();
            var v7 = migration(database, "7");
            assertThat(v7.migrate().migrationsExecuted).isEqualTo(7);
            assertThat(v7.info().current().getVersion().getVersion()).isEqualTo("7");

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
                        INSERT INTO problem_draft (id, problemId, revision, title, tags,
                            createdById, updatedById, createdAt, updatedAt, isDelete)
                        VALUES (41, 31, 7, 'legacy title', '[]', 21, 21,
                                '2026-12-06 10:00:00.123', '2026-12-06 10:00:00.123', 0)
                        """)).isEqualTo(1);
                assertThat(insertAudit(connection, 1, "ARTIFACT_UPLOAD", "SUCCESS")).isEqualTo(1);
                // Neither the publication event nor the PUBLISHED state exists before V8.
                assertCheckViolation(connection, "PROBLEM_PUBLISH", "SUCCESS",
                        "ck_problem_audit_event");
                assertCheckViolation(statement, """
                        UPDATE problem SET status = 'PUBLISHED' WHERE id = 31
                        """, "ck_problem_status");
            }

            var v8 = migration(database, "8");
            assertThat(v8.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(v8.info().current().getVersion().getVersion()).isEqualTo("8");
            v8.validate();

            try (var connection = DriverManager.getConnection(database.getJdbcUrl(),
                    database.getUsername(), database.getPassword());
                 var statement = connection.createStatement()) {
                // The pre-upgrade rows survive untouched and the new pointer starts empty.
                try (var row = statement.executeQuery("""
                        SELECT p.status, p.everPublished, p.currentVersionId, d.revision, d.title
                        FROM problem p JOIN problem_draft d ON d.problemId = p.id WHERE p.id = 31
                        """)) {
                    assertThat(row.next()).isTrue();
                    assertThat(row.getString("status")).isEqualTo("DRAFT");
                    assertThat(row.getBoolean("everPublished")).isFalse();
                    assertThat(row.getObject("currentVersionId")).isNull();
                    assertThat(row.getLong("revision")).isEqualTo(7);
                    assertThat(row.getString("title")).isEqualTo("legacy title");
                }
                try (var row = statement.executeQuery(
                        "SELECT event FROM problem_audit WHERE id = 1")) {
                    assertThat(row.next()).isTrue();
                    assertThat(row.getString("event")).isEqualTo("ARTIFACT_UPLOAD");
                }

                var events = List.of("PROBLEM_CREATE", "PROBLEM_UPDATE", "PROBLEM_DELETE",
                        "ADMIN_ACCESS", "ARTIFACT_UPLOAD", "ARTIFACT_REPLACE", "ARTIFACT_DELETE",
                        "ARTIFACT_ORDER", "VALIDATION_START", "VALIDATION_PASS", "VALIDATION_FAIL",
                        "VALIDATION_INVALIDATE", "VALIDATION_RESULT_REJECTED", "PROGRAM_UPLOAD",
                        "PROGRAM_REPLACE", "PROGRAM_DELETE", "PROBLEM_PUBLISH", "PROBLEM_WITHDRAW");
                for (int index = 0; index < events.size(); index++) {
                    assertThat(insertAudit(connection, index + 2, events.get(index), "SUCCESS"))
                            .as("post-upgrade insert of %s", events.get(index)).isEqualTo(1);
                }
                assertCheckViolation(connection, "PROBLEM_UNPUBLISH", "SUCCESS",
                        "ck_problem_audit_event");

                // A published problem must point at a version; the pointer check is what stops a
                // "served" problem whose version nobody can name.
                assertCheckViolation(statement, """
                        UPDATE problem SET status = 'PUBLISHED' WHERE id = 31
                        """, "ck_problem_current_version");

                assertThat(insertVersion(statement, 51, 1, "PUBLISHED", "NULL", "NULL"))
                        .as("first published version").isEqualTo(1);
                // The generated column allows at most one served version per problem.
                assertDuplicateKey(statement,
                        versionSql(52, 2, "PUBLISHED", "NULL", "NULL"),
                        "uk_problem_version_published");
                assertCheckViolation(statement,
                        versionSql(53, 3, "WITHDRAWN", "NULL", "NULL"),
                        "ck_problem_version_withdrawal");
                assertCheckViolation(statement,
                        versionSql(54, 4, "RETIRED", "21", "'2026-12-06 11:00:00.123'"),
                        "ck_problem_version_status");
                assertCheckViolation(statement, """
                        INSERT INTO problem_version
                            (id, problemId, versionNo, draftId, draftRevision, contentDigest,
                             language, environmentId, validationRoundId, status, publishedById,
                             publishedAt)
                        VALUES (55, 31, 5, 41, 7, '%s', 'JAVA_8', 'java-21-local', 71, 'PUBLISHED',
                                21, '2026-12-06 10:00:00.123')
                        """.formatted(DIGEST), "ck_problem_version_language");
                assertCheckViolation(statement, """
                        INSERT INTO problem_version
                            (id, problemId, versionNo, draftId, draftRevision, contentDigest,
                             language, environmentId, validationRoundId, status, publishedById,
                             publishedAt)
                        VALUES (56, 31, 0, 41, 7, '%s', 'JAVA_21', 'java-21-local', 72, 'PUBLISHED',
                                21, '2026-12-06 10:00:00.123')
                        """.formatted(DIGEST), "ck_problem_version_no");
                assertCheckViolation(statement, """
                        INSERT INTO problem_version
                            (id, problemId, versionNo, draftId, draftRevision, contentDigest,
                             language, environmentId, validationRoundId, status, publishedById,
                             publishedAt)
                        VALUES (57, 31, 6, 41, 7, 'not-a-digest', 'JAVA_21', 'java-21-local', 73,
                                'PUBLISHED', 21, '2026-12-06 10:00:00.123')
                        """, "ck_problem_version_digest");

                // Withdrawal keeps the row and frees the served slot for the next publication.
                assertThat(statement.executeUpdate("""
                        UPDATE problem_version
                        SET status = 'WITHDRAWN', withdrawnById = 21,
                            withdrawnAt = '2026-12-06 12:00:00.123'
                        WHERE id = 51
                        """)).isEqualTo(1);
                assertThat(insertVersion(statement, 58, 2, "PUBLISHED", "NULL", "NULL"))
                        .as("re-publication after withdrawal").isEqualTo(1);
                try (var row = statement.executeQuery(
                        "SELECT COUNT(*) FROM problem_version WHERE problemId = 31")) {
                    assertThat(row.next()).isTrue();
                    assertThat(row.getLong(1)).isEqualTo(2);
                }

                assertThat(statement.executeUpdate("""
                        UPDATE problem
                        SET status = 'PUBLISHED', everPublished = 1, currentVersionId = 58
                        WHERE id = 31
                        """)).isEqualTo(1);
                assertThat(statement.executeUpdate(
                        "UPDATE problem SET status = 'DRAFT', currentVersionId = NULL WHERE id = 31"))
                        .isEqualTo(1);
            }
        }
    }

    private static Flyway migration(MySQLContainer database, String target) {
        return Flyway.configure()
                .dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword())
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }

    private static int insertVersion(java.sql.Statement statement, long id, int versionNo,
                                     String status, String withdrawnById, String withdrawnAt)
            throws SQLException {
        return statement.executeUpdate(versionSql(id, versionNo, status, withdrawnById,
                withdrawnAt));
    }

    private static String versionSql(long id, int versionNo, String status, String withdrawnById,
                                     String withdrawnAt) {
        return """
                INSERT INTO problem_version
                    (id, problemId, versionNo, draftId, draftRevision, contentDigest, language,
                     environmentId, validationRoundId, status, publishedById, publishedAt,
                     withdrawnById, withdrawnAt)
                VALUES (%d, 31, %d, 41, 7, '%s', 'JAVA_21', 'java-21-local', %d, '%s', 21,
                        '2026-12-06 10:00:00.123', %s, %s)
                """.formatted(id, versionNo, DIGEST, 60 + id, status, withdrawnById, withdrawnAt);
    }

    private static void assertCheckViolation(Connection connection, String event, String outcome,
                                             String constraint) {
        assertThatThrownBy(() -> insertAudit(connection, 200, event, outcome))
                .isInstanceOfSatisfying(SQLException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(3819);
                    assertThat(error.getMessage()).contains(constraint);
                });
    }

    private static void assertCheckViolation(java.sql.Statement statement, String sql,
                                             String constraint) {
        assertThatThrownBy(() -> statement.executeUpdate(sql))
                .isInstanceOfSatisfying(SQLException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(3819);
                    assertThat(error.getMessage()).contains(constraint);
                });
    }

    private static void assertDuplicateKey(java.sql.Statement statement, String sql,
                                           String key) {
        assertThatThrownBy(() -> statement.executeUpdate(sql))
                .isInstanceOfSatisfying(SQLException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(1062);
                    assertThat(error.getMessage()).contains(key);
                });
    }

    private static int insertAudit(Connection connection, int id, String event, String outcome)
            throws SQLException {
        try (var statement = connection.prepareStatement(
                "INSERT INTO problem_audit (id, event, outcome) VALUES (?, ?, ?)")) {
            statement.setInt(1, id);
            statement.setString(2, event);
            statement.setString(3, outcome);
            return statement.executeUpdate();
        }
    }
}
