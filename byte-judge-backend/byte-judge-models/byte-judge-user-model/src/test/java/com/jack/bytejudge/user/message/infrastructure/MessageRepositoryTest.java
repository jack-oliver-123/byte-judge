package com.jack.bytejudge.user.message.infrastructure;

import com.jack.bytejudge.user.message.domain.ContestEvent;
import com.jack.bytejudge.user.message.domain.MessageNotFoundException;
import com.jack.bytejudge.user.message.infrastructure.persistence.mapper.MessageMapper;
import com.jack.bytejudge.user.message.infrastructure.persistence.repository.MybatisMessageRepository;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real SQL over a disposable MySQL: dedup, undo-free delivery, isolation, paging and read/delete. */
class MessageRepositoryTest {
    private static MySQLContainer database;
    private static SqlSessionFactory sessions;
    private static MybatisMessageRepository repository;

    @BeforeAll
    static void startDatabase() throws Exception {
        database = new MySQLContainer(DockerImageName.parse("mysql:8.4.13"))
                .withDatabaseName("message_repository_test")
                .withUsername("message_repository_test");
        database.start();
        Flyway.configure().dataSource(database.getJdbcUrl(), database.getUsername(),
                database.getPassword()).locations("classpath:db/migration").load().migrate();
        try (var connection = connect(); var statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO user_account (id, account, password_hash, role, status, auth_epoch,
                                              created_at, updated_at)
                    VALUES (41, 'alice', 'hash', 'user', 'normal', 0, NOW(6), NOW(6)),
                           (42, 'bobby', 'hash', 'user', 'normal', 0, NOW(6), NOW(6))
                    """);
        }
        var configuration = new Configuration(new Environment("test", new JdbcTransactionFactory(),
                new UnpooledDataSource(database.getDriverClassName(), database.getJdbcUrl(),
                        database.getUsername(), database.getPassword())));
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(MessageMapper.class);
        sessions = new SqlSessionFactoryBuilder().build(configuration);
        repository = new MybatisMessageRepository(sessions.openSession(true).getMapper(MessageMapper.class));
    }

    @AfterAll
    static void stopDatabase() {
        if (database != null) database.stop();
    }

    @Test
    void dedupDeletionIsolationPagingAndReadWorkOverRealSql() throws SQLException {
        // Old revision is ignored; a new revision for the same contest produces a new message.
        try (SqlSession session = sessions.openSession(true)) {
            var mapper = session.getMapper(MessageMapper.class);
            mapper.deliver(41, ContestEvent.REGISTERED.name(), 7, 1,
                    ContestEvent.REGISTERED.title(), ContestEvent.REGISTERED.summary(), "/contests/7");
        }
        repository.deliver(41, ContestEvent.REGISTERED, 7, 1);
        assertThat(repository.count(41, null)).isEqualTo(1L);
        assertThat(repository.count(41, "UNREAD")).isEqualTo(1L);
        assertThat(repository.count(42, null)).isZero();

        repository.deliver(41, ContestEvent.CANCELLED, 8, 3);
        repository.deliver(41, ContestEvent.SETTLED, 7, 4);
        repository.deliver(41, ContestEvent.REJUDGED, 7, 5);
        var all = repository.page(41, null, 1, 10);
        assertThat(all).hasSize(4);
        assertThat(all.get(0).eventType()).isEqualTo("REJUDGED");
        assertThat(all.get(0).targetPath()).isEqualTo("/contests/7");
        assertThat(all.stream().filter(m -> m.eventType().equals("CANCELLED")).findFirst().orElseThrow().targetPath())
                .isNull();
        assertThat(repository.page(41, null, 2, 10)).isEmpty();
        assertThat(repository.page(41, "UNREAD", 1, 10)).hasSize(4);
        assertThat(repository.page(41, "READ", 1, 10)).isEmpty();
        assertThat(repository.page(42, null, 1, 10)).isEmpty();

        long firstId = all.get(3).id();
        assertThatThrownBy(() -> repository.find(42, firstId)).isInstanceOf(MessageNotFoundException.class);
        assertThatThrownBy(() -> repository.markRead(42, firstId)).isInstanceOf(MessageNotFoundException.class);
        assertThatThrownBy(() -> repository.delete(42, firstId)).isInstanceOf(MessageNotFoundException.class);
        repository.markRead(41, firstId);
        assertThat(repository.page(41, "READ", 1, 10)).hasSize(1);
        assertThat(repository.page(41, "UNREAD", 1, 10)).hasSize(3);

        repository.delete(41, firstId);
        assertThat(repository.count(41, null)).isEqualTo(3L);
        assertThatThrownBy(() -> repository.find(41, firstId)).isInstanceOf(MessageNotFoundException.class);
        repository.deliver(41, ContestEvent.REGISTERED, 7, 1);
        assertThat(repository.count(41, null)).isEqualTo(3L);
        try (var connection = connect(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT deleted_at FROM user_message WHERE id = " + firstId)) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getTimestamp(1)).isNotNull();
        }
        // A new revision of the same contest event is a distinct notification.
        repository.deliver(41, ContestEvent.RESCHEDULED, 7, 2);
        assertThat(repository.count(41, null)).isEqualTo(4L);
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(database.getJdbcUrl(), database.getUsername(),
                database.getPassword());
    }
}
