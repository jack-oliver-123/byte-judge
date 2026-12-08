package com.jack.bytejudge.problem.audit;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V7 is an incremental upgrade: V1-V6 rows and events must survive the CHECK widening, and the new
 * program table must accept one slot per language while rejecting every value its checks forbid.
 */
class ProblemDraftProgramMigrationTest {
    private static final String DIGEST = "a".repeat(64);

    @Test
    void v7PreservesLegacyDataAndEnforcesTheProgramSlotRules() throws SQLException {
        try (var database = new MySQLContainer(DockerImageName.parse("mysql:8.4.13"))) {
            database.start();
            var v6 = migration(database, "6");
            assertThat(v6.migrate().migrationsExecuted).isEqualTo(6);
            assertThat(v6.info().current().getVersion().getVersion()).isEqualTo("6");

            try (var connection = DriverManager.getConnection(database.getJdbcUrl(),
                    database.getUsername(), database.getPassword());
                 var statement = connection.createStatement()) {
                insertLegacyRows(statement);
                assertCheckViolation(connection, "PROGRAM_UPLOAD", "ck_problem_audit_event");
            }

            var v7 = migration(database, "7");
            assertThat(v7.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(v7.info().current().getVersion().getVersion()).isEqualTo("7");
            v7.validate();

            try (var connection = DriverManager.getConnection(database.getJdbcUrl(),
                    database.getUsername(), database.getPassword());
                 var statement = connection.createStatement()) {
                assertLegacyRowsSurvived(statement);
                assertEveryAuditEventIsWritable(connection);
                assertProgramSlotRules(statement, connection);
            }
        }
    }

    private static void insertLegacyRows(Statement statement) throws SQLException {
        assertThat(statement.executeUpdate("""
                INSERT INTO problem (id, problemNo, currentDraftId, status, everPublished,
                    createdById, createdAt, updatedAt, isDelete)
                VALUES (31, 1000, 41, 'DRAFT', 0, 21, '2026-12-08 10:00:00.123',
                        '2026-12-08 10:00:00.123', 0)
                """)).isEqualTo(1);
        assertThat(statement.executeUpdate("""
                INSERT INTO problem_draft (id, problemId, revision, title, tags,
                    createdById, updatedById, createdAt, updatedAt, isDelete)
                VALUES (41, 31, 7, 'legacy title', '[]', 21, 21,
                        '2026-12-08 10:00:00.123', '2026-12-08 10:00:00.123', 0)
                """)).isEqualTo(1);
        assertThat(statement.executeUpdate("""
                INSERT INTO problem_artifact
                    (id, problemId, draftId, contentDigest, byteSize, fileName, kind, caseOrder,
                     displayOrder)
                VALUES (51, 31, 41, '%s', 4, 'input.txt', 'SAMPLE_INPUT', 1, 0)
                """.formatted(DIGEST))).isEqualTo(1);
        assertThat(statement.executeUpdate("""
                INSERT INTO problem_validation_round
                    (id, problemId, draftId, draftRevision, contentDigest, language, environmentId,
                     roundNo, status, startedAt, createdById, updatedById)
                VALUES (61, 31, 41, 7, '%s', 'JAVA_21', 'java-21-local', 1, 'RUNNING',
                        '2026-12-08 10:01:00.123', 21, 21)
                """.formatted(DIGEST))).isEqualTo(1);
        assertThat(statement.executeUpdate("""
                INSERT INTO problem_audit
                    (id, operatorId, operatorAccount, event, outcome, reason, problemId, requestId,
                     occurredAt)
                VALUES (1, 21, 'legacy_admin', 'ARTIFACT_UPLOAD', 'SUCCESS', 'REGISTERED', 31,
                        'before-v7', '2026-12-08 10:00:00.123')
                """)).isEqualTo(1);
    }

    private static void assertLegacyRowsSurvived(Statement statement) throws SQLException {
        try (var row = statement.executeQuery("SELECT revision FROM problem_draft WHERE id = 41")) {
            assertThat(row.next()).isTrue();
            assertThat(row.getLong("revision")).isEqualTo(7L);
        }
        try (var row = statement.executeQuery("SELECT event, reason FROM problem_audit WHERE id = 1")) {
            assertThat(row.next()).isTrue();
            assertThat(List.of(row.getString("event"), row.getString("reason")))
                    .containsExactly("ARTIFACT_UPLOAD", "REGISTERED");
        }
        try (var row = statement.executeQuery("SELECT kind FROM problem_artifact WHERE id = 51")) {
            assertThat(row.next()).isTrue();
            assertThat(row.getString("kind")).isEqualTo("SAMPLE_INPUT");
        }
        try (var row = statement.executeQuery(
                "SELECT status FROM problem_validation_round WHERE id = 61")) {
            assertThat(row.next()).isTrue();
            assertThat(row.getString("status")).isEqualTo("RUNNING");
        }
        try (var row = statement.executeQuery("SELECT COUNT(*) FROM problem_draft_program")) {
            assertThat(row.next()).isTrue();
            assertThat(row.getInt(1)).isZero();
        }
    }

    private static void assertEveryAuditEventIsWritable(Connection connection) throws SQLException {
        var events = List.of("PROBLEM_CREATE", "PROBLEM_UPDATE", "PROBLEM_DELETE", "ADMIN_ACCESS",
                "ARTIFACT_UPLOAD", "ARTIFACT_REPLACE", "ARTIFACT_DELETE", "ARTIFACT_ORDER",
                "VALIDATION_START", "VALIDATION_PASS", "VALIDATION_FAIL", "VALIDATION_INVALIDATE",
                "VALIDATION_RESULT_REJECTED", "PROGRAM_UPLOAD", "PROGRAM_REPLACE", "PROGRAM_DELETE");
        for (int index = 0; index < events.size(); index++) {
            assertThat(insertAudit(connection, index + 2, events.get(index)))
                    .as("post-upgrade insert of %s", events.get(index)).isEqualTo(1);
        }
        assertCheckViolation(connection, "PROGRAM_UNKNOWN", "ck_problem_audit_event");
    }

    private static void assertProgramSlotRules(Statement statement, Connection connection)
            throws SQLException {
        assertThat(statement.executeUpdate("""
                INSERT INTO problem_draft_program
                    (id, draftId, language, contentDigest, byteSize, fileName, createdById,
                     updatedById)
                VALUES (71, 41, 'JAVA_21', '%s', 12, 'Validation.java', 21, 21)
                """.formatted(DIGEST))).isEqualTo(1);

        // One row per (draftId, language): the second registration is a duplicate, not a replace.
        assertThatThrownBy(() -> statement.executeUpdate("""
                INSERT INTO problem_draft_program
                    (id, draftId, language, contentDigest, byteSize, fileName, createdById,
                     updatedById)
                VALUES (72, 41, 'JAVA_21', '%s', 12, 'Other.java', 21, 21)
                """.formatted(DIGEST)))
                .isInstanceOfSatisfying(SQLException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(1062));

        assertCheckViolation(statement, programInsert(73, "'JAVA_8'", "'%s'".formatted(DIGEST), 12),
                "ck_problem_draft_program_language");
        assertCheckViolation(statement, programInsert(74, "'JAVA_21'", "'not-a-digest'", 12),
                "ck_problem_draft_program_digest");
        assertCheckViolation(statement, programInsert(75, "'JAVA_21'", "'%s'".formatted(DIGEST), 0),
                "ck_problem_draft_program_size");
        assertCheckViolation(statement,
                programInsert(76, "'JAVA_21'", "'%s'".formatted(DIGEST), 1_048_577),
                "ck_problem_draft_program_size");
    }

    private static String programInsert(int id, String language, String digest, long byteSize) {
        return """
                INSERT INTO problem_draft_program
                    (id, draftId, language, contentDigest, byteSize, fileName, createdById,
                     updatedById)
                VALUES (%d, 41, %s, %s, %d, 'Validation.java', 21, 21)
                """.formatted(id, language, digest, byteSize);
    }

    private static Flyway migration(MySQLContainer database, String target) {
        return Flyway.configure()
                .dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword())
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }

    private static void assertCheckViolation(Connection connection, String event, String constraint)
            throws SQLException {
        assertThatThrownBy(() -> insertAudit(connection, 200, event))
                .isInstanceOfSatisfying(SQLException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(3819);
                    assertThat(error.getMessage()).contains(constraint);
                });
    }

    private static void assertCheckViolation(Statement statement, String sql, String constraint) {
        assertThatThrownBy(() -> statement.executeUpdate(sql))
                .isInstanceOfSatisfying(SQLException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(3819);
                    assertThat(error.getMessage()).contains(constraint);
                });
    }

    private static int insertAudit(Connection connection, int id, String event) throws SQLException {
        try (var statement = connection.prepareStatement(
                "INSERT INTO problem_audit (id, event, outcome) VALUES (?, ?, 'SUCCESS')")) {
            statement.setInt(1, id);
            statement.setString(2, event);
            return statement.executeUpdate();
        }
    }
}
