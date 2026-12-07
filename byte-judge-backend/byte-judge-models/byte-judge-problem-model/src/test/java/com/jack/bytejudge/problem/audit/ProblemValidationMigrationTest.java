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

/** V6 is an incremental upgrade: V1-V5 rows and events must survive the CHECK widening. */
class ProblemValidationMigrationTest {
    @Test
    void v6PreservesLegacyDataAndAcceptsOnlyTheKnownEvents() throws SQLException {
        try (var database = new MySQLContainer(DockerImageName.parse("mysql:8.4.13"))) {
            database.start();
            var v5 = migration(database, "5");
            assertThat(v5.migrate().migrationsExecuted).isEqualTo(5);
            assertThat(v5.info().current().getVersion().getVersion()).isEqualTo("5");

            try (var connection = DriverManager.getConnection(database.getJdbcUrl(),
                    database.getUsername(), database.getPassword());
                 var statement = connection.createStatement()) {
                assertThat(statement.executeUpdate("""
                        INSERT INTO problem_audit
                            (id, operatorId, operatorAccount, event, outcome, reason, problemId, requestId, occurredAt)
                        VALUES (1, 21, 'legacy_admin', 'ARTIFACT_UPLOAD', 'SUCCESS', 'REGISTERED',
                                31, 'before-v6', '2026-12-06 10:00:00.123')
                        """)).isEqualTo(1);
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
                assertCheckViolation(connection, "VALIDATION_START", "SUCCESS",
                        "ck_problem_audit_event");
            }

            var v6 = migration(database, "6");
            assertThat(v6.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(v6.info().current().getVersion().getVersion()).isEqualTo("6");
            v6.validate();

            try (var connection = DriverManager.getConnection(database.getJdbcUrl(),
                    database.getUsername(), database.getPassword());
                 var statement = connection.createStatement()) {
                try (var row = statement.executeQuery("""
                        SELECT operatorId, operatorAccount, event, outcome, reason, problemId, requestId, occurredAt
                        FROM problem_audit WHERE id = 1
                        """)) {
                    assertThat(row.next()).isTrue();
                    assertThat(List.of(row.getString("operatorId"), row.getString("operatorAccount"),
                            row.getString("event"), row.getString("outcome"), row.getString("reason"),
                            row.getString("problemId"), row.getString("requestId"), row.getString("occurredAt")))
                            .containsExactly("21", "legacy_admin", "ARTIFACT_UPLOAD", "SUCCESS",
                                    "REGISTERED", "31", "before-v6", "2026-12-06 10:00:00.123");
                }
                try (var row = statement.executeQuery(
                        "SELECT revision FROM problem_draft WHERE id = 41")) {
                    assertThat(row.next()).isTrue();
                    assertThat(row.getLong("revision")).isEqualTo(7);
                }

                var events = List.of("PROBLEM_CREATE", "PROBLEM_UPDATE", "PROBLEM_DELETE",
                        "ADMIN_ACCESS", "ARTIFACT_UPLOAD", "ARTIFACT_REPLACE", "ARTIFACT_DELETE",
                        "ARTIFACT_ORDER", "VALIDATION_START", "VALIDATION_PASS", "VALIDATION_FAIL",
                        "VALIDATION_INVALIDATE", "VALIDATION_RESULT_REJECTED");
                for (int index = 0; index < events.size(); index++) {
                    assertThat(insertAudit(connection, index + 2, events.get(index), "SUCCESS"))
                            .as("post-upgrade insert of %s", events.get(index)).isEqualTo(1);
                }
                assertCheckViolation(connection, "VALIDATION_UNKNOWN", "SUCCESS",
                        "ck_problem_audit_event");
                assertCheckViolation(connection, "VALIDATION_START", "UNKNOWN",
                        "ck_problem_audit_outcome");

                String digest = "a".repeat(64);
                assertThat(statement.executeUpdate("""
                        INSERT INTO problem_validation_round
                            (id, problemId, draftId, draftRevision, contentDigest, language,
                             environmentId, roundNo, status, startedAt, createdById, updatedById)
                        VALUES (51, 31, 41, 7, '%s', 'JAVA_21', 'java-21-local', 1, 'RUNNING',
                                '2026-12-06 10:01:00.123', 21, 21)
                        """.formatted(digest))).isEqualTo(1);
                assertThat(statement.executeUpdate("""
                        INSERT INTO problem_validation_case_result
                            (id, roundId, caseNo, kind, caseOrder, displayOrder, artifactDigest)
                        VALUES (61, 51, 1, 'SAMPLE_INPUT', 1, 0, '%s')
                        """.formatted(digest))).isEqualTo(1);
                assertCheckViolation(statement, """
                        INSERT INTO problem_validation_round
                            (id, problemId, draftId, draftRevision, contentDigest, language,
                             environmentId, roundNo, status, createdById, updatedById)
                        VALUES (52, 31, 41, 7, '%s', 'JAVA_8', 'java-21-local', 1, 'RUNNING', 21, 21)
                        """.formatted(digest), "ck_problem_validation_round_language");
                assertCheckViolation(statement, """
                        INSERT INTO problem_validation_case_result
                            (id, roundId, caseNo, kind, caseOrder, displayOrder, artifactDigest, verdict)
                        VALUES (62, 51, 2, 'SAMPLE_INPUT', 1, 0, '%s', 'UNKNOWN')
                        """.formatted(digest), "ck_problem_validation_case_result_verdict");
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

    private static void assertCheckViolation(Connection connection, String event, String outcome,
                                             String constraint) throws SQLException {
        assertThatThrownBy(() -> insertAudit(connection, 100, event, outcome))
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
