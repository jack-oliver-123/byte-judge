package com.jack.bytejudge.user.message.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Timestamp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Incremental upgrade: V8 accounts and auth rows survive V9, and the unique/tombstone rules hold. */
class MessageMigrationTest {
    @Test
    void v9UpgradePreservesOldDataAndKeepsDeletedEventsDeduped() throws SQLException {
        try (var database = new MySQLContainer(DockerImageName.parse("mysql:8.4.13"))
                .withDatabaseName("message_migration_test")
                .withUsername("message_migration_test")) {
            database.start();
            var v8 = Flyway.configure().dataSource(database.getJdbcUrl(), database.getUsername(),
                    database.getPassword()).locations("classpath:db/migration").target("8").load();
            assertThat(v8.migrate().migrationsExecuted).isEqualTo(8);
            try (var connection = connect(database); var statement = connection.createStatement()) {
                assertThat(statement.executeUpdate("""
                        INSERT INTO user_account (id, account, password_hash, role, status, auth_epoch,
                                                  nickname, created_at, updated_at)
                        VALUES (51, 'legacy_user', 'stored-hash', 'user', 'normal', 6, '旧昵称',
                                '2026-01-02 03:04:05.123456', '2026-01-02 03:04:05.123456')
                        """)).isEqualTo(1);
                assertThat(statement.executeUpdate("""
                        INSERT INTO user_account (id, account, password_hash, role, status, auth_epoch,
                                                  nickname, created_at, updated_at)
                        VALUES (52, 'other_user', 'stored-hash', 'user', 'normal', 6, '其他用户',
                                '2026-01-02 03:04:05.123456', '2026-01-02 03:04:05.123456')
                        """)).isEqualTo(1);
            }

            var v9 = Flyway.configure().dataSource(database.getJdbcUrl(), database.getUsername(),
                    database.getPassword()).locations("classpath:db/migration").load();
            assertThat(v9.migrate().migrationsExecuted).isEqualTo(1);
            v9.validate();
            try (var connection = connect(database); var statement = connection.createStatement()) {
                // Old data is untouched and new notifications are ordered by createdAt/id desc.
                try (var rows = statement.executeQuery("SELECT nickname FROM user_account WHERE id = 51")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo("旧昵称");
                }
                statement.executeUpdate("""
                        INSERT INTO user_message (recipient_id, event_type, contest_id, object_revision,
                                                  title, summary, target_path, created_at)
                        VALUES (51, 'REGISTERED', 7, 1, '报名成功', '你已成功报名。', '/contests/7',
                                '2026-01-02 03:04:05.123456')
                        """);
                statement.executeUpdate("""
                        INSERT INTO user_message (recipient_id, event_type, contest_id, object_revision,
                                                  title, summary, target_path, created_at)
                        VALUES (51, 'RESCHEDULED', 7, 2, '竞赛改期', '赛程已变更。', '/contests/7',
                                '2026-01-02 03:04:06.123456')
                        """);
                statement.executeUpdate("""
                        INSERT INTO user_message (recipient_id, event_type, contest_id, object_revision,
                                                  title, summary, target_path, created_at)
                        VALUES (52, 'REGISTERED', 7, 1, '报名成功', '你已成功报名。', '/contests/7',
                                '2026-01-02 03:04:07.123456')
                        """);
                assertThatThrownBy(() -> statement.executeUpdate("""
                        INSERT INTO user_message (recipient_id, event_type, contest_id, object_revision,
                                                  title, summary, target_path, created_at)
                        VALUES (51, 'REGISTERED', 7, 1, '重复', '不得重复。', '/contests/7',
                                '2026-01-02 03:04:08.123456')
                        """)).hasMessageContaining("uk_user_message_event");
                assertThatThrownBy(() -> statement.executeUpdate("""
                        INSERT INTO user_message (recipient_id, event_type, contest_id, object_revision,
                                                  title, summary, target_path, created_at)
                        VALUES (51, 'FORGED', 7, 9, '伪造', '不得伪造。', '/contests/7',
                                '2026-01-02 03:04:08.123456')
                        """)).hasMessageContaining("ck_user_message_event");

                statement.executeUpdate("""
                        UPDATE user_message SET deleted_at = '2026-01-03 00:00:00.000000',
                               read_at = '2026-01-02 04:00:00.000000'
                        WHERE recipient_id = 51 AND event_type = 'REGISTERED' AND contest_id = 7
                        """);
                assertThatThrownBy(() -> statement.executeUpdate("""
                        INSERT INTO user_message (recipient_id, event_type, contest_id, object_revision,
                                                  title, summary, target_path, created_at)
                        VALUES (51, 'REGISTERED', 7, 1, '复活', '不得复活。', '/contests/7',
                                '2026-01-02 03:04:09.123456')
                        """)).hasMessageContaining("uk_user_message_event");
                try (var rows = statement.executeQuery("""
                        SELECT COUNT(*) FROM user_message
                        WHERE recipient_id = 51 AND deleted_at IS NULL AND read_at IS NULL
                        """)) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getLong(1)).isEqualTo(1L);
                }
            }
        }
    }

    private static Connection connect(MySQLContainer database) throws SQLException {
        return DriverManager.getConnection(database.getJdbcUrl(), database.getUsername(),
                database.getPassword());
    }
}
