package com.jack.bytejudge.user.adminuser.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Incremental upgrade: the profile columns must land on a database that already holds accounts. */
class AdminUserManagementMigrationTest {

    @Test
    void v4AndV5UpgradeAnOldDatabaseWithoutDroppingExistingAccounts() throws SQLException {
        try (var database = new MySQLContainer(DockerImageName.parse("mysql:8.4.13"))
                .withDatabaseName("admin_user_migration_test")
                .withUsername("admin_user_migration_test")) {
            database.start();
            var v3 = migration(database, "3");
            assertThat(v3.migrate().migrationsExecuted).isEqualTo(3);

            try (var connection = connect(database); var statement = connection.createStatement()) {
                assertThat(statement.executeUpdate("""
                        INSERT INTO user_account (id, account, password_hash, role, status, auth_epoch,
                                                  created_at, updated_at)
                        VALUES (41, 'legacy_user', 'stored-hash', 'user', 'normal', 6,
                                '2026-01-02 03:04:05.123456', '2026-01-02 03:04:05.123456')
                        """)).isEqualTo(1);
            }

            var v4 = migration(database, "4");
            assertThat(v4.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(v4.info().current().getVersion().getVersion()).isEqualTo("4");

            try (var connection = connect(database); var statement = connection.createStatement()) {
                try (var rows = statement.executeQuery("""
                        SELECT COLUMN_NAME, IS_NULLABLE, DATA_TYPE
                        FROM information_schema.COLUMNS
                        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user_account'
                          AND COLUMN_NAME IN ('nickname', 'phone', 'phone_digits')
                        ORDER BY COLUMN_NAME
                        """)) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo("nickname");
                    assertThat(rows.getString(2)).isEqualTo("YES");
                    assertThat(rows.getString(3)).isEqualTo("varchar");
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo("phone");
                    assertThat(rows.getString(2)).isEqualTo("YES");
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo("phone_digits");
                    assertThat(rows.getString(2)).isEqualTo("YES");
                    assertThat(rows.next()).isFalse();
                }
                try (var rows = statement.executeQuery("""
                        SELECT INDEX_NAME, NON_UNIQUE, COLUMN_NAME, SEQ_IN_INDEX
                        FROM information_schema.STATISTICS
                        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user_account'
                          AND INDEX_NAME IN ('ix_user_account_phone_digits', 'ix_user_account_role_created')
                        ORDER BY INDEX_NAME, SEQ_IN_INDEX
                        """)) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo("ix_user_account_phone_digits");
                    assertThat(rows.getInt(2)).isEqualTo(1);
                    assertThat(rows.getString(3)).isEqualTo("phone_digits");
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo("ix_user_account_role_created");
                    assertThat(rows.getInt(2)).isEqualTo(1);
                    assertThat(rows.getString(3)).isEqualTo("role");
                    assertThat(rows.getInt(4)).isEqualTo(1);
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(3)).isEqualTo("created_at");
                    assertThat(rows.getInt(4)).isEqualTo(2);
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(3)).isEqualTo("id");
                    assertThat(rows.getInt(4)).isEqualTo(3);
                    assertThat(rows.next()).isFalse();
                }
                try (var rows = statement.executeQuery("""
                        SELECT nickname, phone, phone_digits, auth_epoch FROM user_account WHERE id = 41
                        """)) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isNull();
                    assertThat(rows.getString(2)).isNull();
                    assertThat(rows.getString(3)).isNull();
                    assertThat(rows.getLong(4)).isEqualTo(6L);
                }
            }

            var v5 = migration(database, "5");
            assertThat(v5.migrate().migrationsExecuted).isEqualTo(1);
            v5.validate();

            try (var connection = connect(database); var statement = connection.createStatement()) {
                assertThat(statement.executeUpdate("""
                        INSERT INTO admin_user_audit
                            (id, operatorId, targetId, event, outcome, reason, requestId, occurredAt)
                        VALUES (1, 9, 41, 'PHONE_REVEAL', 'SUCCESS', '核对订单', 'req-1',
                                '2026-12-09 10:00:00.123')
                        """)).isEqualTo(1);
                assertThat(statement.executeUpdate("""
                        INSERT INTO admin_user_audit (id, operatorId, targetId, event, outcome)
                        VALUES (2, 9, 41, 'DISABLE', 'SUCCESS')
                        """)).isEqualTo(1);
                try (var rows = statement.executeQuery("""
                        SELECT reason FROM admin_user_audit WHERE id = 1
                        """)) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo("核对订单");
                }
                assertThatThrownBy(() -> statement.executeUpdate("""
                        INSERT INTO admin_user_audit (id, operatorId, targetId, event, outcome)
                        VALUES (3, 9, 41, 'DELETE', 'SUCCESS')
                        """)).isInstanceOfSatisfying(SQLException.class, error -> {
                            assertThat(error.getErrorCode()).isEqualTo(3819);
                            assertThat(error.getMessage()).contains("ck_admin_user_audit_event");
                        });
                assertThatThrownBy(() -> statement.executeUpdate("""
                        INSERT INTO admin_user_audit (id, operatorId, targetId, event, outcome)
                        VALUES (4, 9, 41, 'ENABLE', 'UNKNOWN')
                        """)).isInstanceOfSatisfying(SQLException.class, error -> {
                            assertThat(error.getErrorCode()).isEqualTo(3819);
                            assertThat(error.getMessage()).contains("ck_admin_user_audit_outcome");
                        });
                try (var rows = statement.executeQuery("SELECT COUNT(*) FROM admin_user_audit")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt(1)).isEqualTo(2);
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

    private static Connection connect(MySQLContainer database) throws SQLException {
        return DriverManager.getConnection(database.getJdbcUrl(), database.getUsername(),
                database.getPassword());
    }
}
