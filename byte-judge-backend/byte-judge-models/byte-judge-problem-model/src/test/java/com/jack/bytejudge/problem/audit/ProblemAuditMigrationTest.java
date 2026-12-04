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

class ProblemAuditMigrationTest {
    @Test
    void v5PreservesExistingAuditRowsAndExtendsOnlyTheAllowedEvents() throws SQLException {
        try (var database = new MySQLContainer(DockerImageName.parse("mysql:8.4.13"))) {
            database.start();
            var v4 = migration(database, "4");
            assertThat(v4.migrate().migrationsExecuted).isEqualTo(4);
            assertThat(v4.info().current().getVersion().getVersion()).isEqualTo("4");

            try (var connection = DriverManager.getConnection(database.getJdbcUrl(),
                    database.getUsername(), database.getPassword());
                 var statement = connection.createStatement()) {
                assertThat(statement.executeUpdate("""
                        INSERT INTO problem_audit
                            (id, operatorId, operatorAccount, event, outcome, reason, problemId, requestId, occurredAt)
                        VALUES (1, 21, 'legacy_admin', 'ARTIFACT_UPLOAD', 'SUCCESS', 'REGISTERED',
                                31, 'before-v5', '2026-12-03 10:00:00.123')
                        """)).isEqualTo(1);
                assertCheckViolation(connection, "ARTIFACT_REPLACE", "SUCCESS", "ck_problem_audit_event");
            }

            var v5 = migration(database, "5");
            assertThat(v5.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(v5.info().current().getVersion().getVersion()).isEqualTo("5");
            v5.validate();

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
                            .containsExactly("21", "legacy_admin", "ARTIFACT_UPLOAD", "SUCCESS", "REGISTERED",
                                    "31", "before-v5", "2026-12-03 10:00:00.123");
                }

                var events = List.of("PROBLEM_CREATE", "PROBLEM_UPDATE", "PROBLEM_DELETE", "ADMIN_ACCESS",
                        "ARTIFACT_UPLOAD", "ARTIFACT_REPLACE", "ARTIFACT_DELETE", "ARTIFACT_ORDER");
                for (int index = 0; index < events.size(); index++) {
                    assertThat(insertAudit(connection, index + 2, events.get(index), "SUCCESS"))
                            .as("post-upgrade insert of %s", events.get(index)).isEqualTo(1);
                }
                assertCheckViolation(connection, "ARTIFACT_UNKNOWN", "SUCCESS", "ck_problem_audit_event");
                assertCheckViolation(connection, "ARTIFACT_ORDER", "UNKNOWN", "ck_problem_audit_outcome");
                try (var rows = statement.executeQuery("SELECT COUNT(*) FROM problem_audit")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt(1)).isEqualTo(9);
                }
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

    private static void assertCheckViolation(Connection connection, String event, String outcome, String constraint) {
        assertThatThrownBy(() -> insertAudit(connection, 100, event, outcome))
                .isInstanceOfSatisfying(SQLException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(3819);
                    assertThat(error.getMessage()).contains(constraint);
                });
    }

    private static int insertAudit(Connection connection, int id, String event, String outcome) throws SQLException {
        try (var statement = connection.prepareStatement(
                "INSERT INTO problem_audit (id, event, outcome) VALUES (?, ?, ?)")) {
            statement.setInt(1, id);
            statement.setString(2, event);
            statement.setString(3, outcome);
            return statement.executeUpdate();
        }
    }
}
