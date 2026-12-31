package com.jack.bytejudge.user.selfprofile.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Incremental upgrade: V6/V7/V8 must preserve existing accounts and old audit rows. */
class SelfProfileMigrationTest {

    @Test
    void v6V7AndV8UpgradeAnOldDatabaseWithoutChangingExistingFacts() throws SQLException {
        try (var database = new MySQLContainer(DockerImageName.parse("mysql:8.4.13"))
                .withDatabaseName("self_profile_migration_test")
                .withUsername("self_profile_migration_test")) {
            database.start();
            var v5 = migration(database, "5");
            assertThat(v5.migrate().migrationsExecuted).isEqualTo(5);
            try (var connection = connect(database); var statement = connection.createStatement()) {
                assertThat(statement.executeUpdate("""
                        INSERT INTO user_account (id, account, password_hash, role, status, auth_epoch,
                                                  nickname, created_at, updated_at)
                        VALUES (51, 'legacy_user', 'stored-hash', 'user', 'normal', 6, '旧昵称',
                                '2026-01-02 03:04:05.123456', '2026-01-02 03:04:05.123456')
                        """)).isEqualTo(1);
                assertThat(statement.executeUpdate("""
                        INSERT INTO auth_audit (id, userId, account, event, outcome, requestId)
                        VALUES (71, 51, 'legacy_user', 'LOGIN', 'SUCCESS', 'legacy-request')
                        """)).isEqualTo(1);
            }

            var v6 = migration(database, "6");
            assertThat(v6.migrate().migrationsExecuted).isEqualTo(1);
            var v7 = migration(database, "7");
            assertThat(v7.migrate().migrationsExecuted).isEqualTo(1);
            var v8 = migration(database, "8");
            assertThat(v8.migrate().migrationsExecuted).isEqualTo(1);
            v8.validate();

            try (var connection = connect(database); var statement = connection.createStatement()) {
                try (var rows = statement.executeQuery("""
                        SELECT bio, nickname, auth_epoch FROM user_account WHERE id = 51
                        """)) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isNull();
                    assertThat(rows.getString(2)).isEqualTo("旧昵称");
                    assertThat(rows.getLong(3)).isEqualTo(6L);
                }
                try (var rows = statement.executeQuery("""
                        SELECT event, outcome FROM auth_audit WHERE id = 71
                        """)) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo("LOGIN");
                    assertThat(rows.getString(2)).isEqualTo("SUCCESS");
                }
                // New events are accepted; the CHECK still rejects unrelated event names.
                assertThat(statement.executeUpdate("""
                        INSERT INTO auth_audit (id, userId, account, event, outcome)
                        VALUES (72, 51, 'legacy_user', 'PASSWORD_CHANGE', 'SUCCESS')
                        """)).isEqualTo(1);
                assertThat(statement.executeUpdate("""
                        INSERT INTO auth_audit (id, userId, account, event, outcome)
                        VALUES (73, 51, 'legacy_user', 'REGISTER', 'SUCCESS')
                        """)).isEqualTo(1);
                assertThatThrownBy(() -> statement.executeUpdate("""
                        INSERT INTO auth_audit (id, userId, account, event, outcome)
                        VALUES (74, 51, 'legacy_user', 'EVIL', 'SUCCESS')
                        """)).hasMessageContaining("ck_auth_audit_event");
            }
        }
    }

    private static Flyway migration(MySQLContainer database, String target) {
        return Flyway.configure().dataSource(database.getJdbcUrl(), database.getUsername(),
                        database.getPassword()).locations("classpath:db/migration")
                .target(target).load();
    }

    private static Connection connect(MySQLContainer database) throws SQLException {
        return DriverManager.getConnection(database.getJdbcUrl(), database.getUsername(),
                database.getPassword());
    }
}
