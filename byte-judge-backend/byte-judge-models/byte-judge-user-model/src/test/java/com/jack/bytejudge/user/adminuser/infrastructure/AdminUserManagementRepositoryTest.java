package com.jack.bytejudge.user.adminuser.infrastructure;

import com.baomidou.mybatisplus.core.incrementer.DefaultIdentifierGenerator;
import com.jack.bytejudge.user.adminuser.application.AdminActor;
import com.jack.bytejudge.user.adminuser.application.AdminUserService;
import com.jack.bytejudge.user.adminuser.application.UserSearchCriteria;
import com.jack.bytejudge.user.adminuser.application.command.SearchUsersCommand;
import com.jack.bytejudge.user.adminuser.application.result.PhoneReveal;
import com.jack.bytejudge.user.adminuser.domain.UserNotFoundException;
import com.jack.bytejudge.user.adminuser.domain.model.UserListItem;
import com.jack.bytejudge.user.adminuser.infrastructure.persistence.mapper.AdminUserAuditMapper;
import com.jack.bytejudge.user.adminuser.infrastructure.persistence.mapper.AdminUserMapper;
import com.jack.bytejudge.user.adminuser.infrastructure.persistence.repository.MybatisAdminUserAudit;
import com.jack.bytejudge.user.adminuser.infrastructure.persistence.repository.MybatisAdminUserRepository;
import com.jack.bytejudge.user.selfprofile.infrastructure.persistence.mapper.SelfProfileMapper;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real SQL over a disposable MySQL: the mapper, not a hand-written mirror, is under test. */
class AdminUserManagementRepositoryTest {
    private static final String MOBILE = "138" + "0013" + "8000";
    private static final String OTHER_MOBILE = "139" + "0013" + "8000";
    private static final AdminActor ACTOR = new AdminActor(9L, "admin_one", "request-1");

    private static MySQLContainer database;
    private static SqlSessionFactory sessions;

    @BeforeAll
    static void startDatabase() throws Exception {
        database = new MySQLContainer(DockerImageName.parse("mysql:8.4.13"))
                .withDatabaseName("admin_user_repository_test")
                .withUsername("admin_user_repository_test");
        database.start();
        Flyway.configure().dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword())
                .locations("classpath:db/migration").load().migrate();

        var dataSource = new UnpooledDataSource("com.mysql.cj.jdbc.Driver", database.getJdbcUrl(),
                database.getUsername(), database.getPassword());
        var environment = new Environment("admin-user-test", new JdbcTransactionFactory(), dataSource);
        var configuration = new Configuration(environment);
        configuration.addMapper(AdminUserMapper.class);
        configuration.addMapper(AdminUserAuditMapper.class);
        configuration.addMapper(SelfProfileMapper.class);
        sessions = new SqlSessionFactoryBuilder().build(configuration);
        seed();
    }

    @AfterAll
    static void stopDatabase() {
        if (database != null) {
            database.stop();
        }
    }

    @Test
    void paginationAndTieBreakOrderingAreStableAcrossPages() {
        try (SqlSession session = sessions.openSession(false)) {
            AdminUserService service = service(session);
            var first = service.search(criteria(null, null, null, null, 1, 10), ACTOR);
            assertThat(first.total()).isEqualTo(4L);
            assertThat(ids(first.items())).containsExactly(4L, 3L, 2L, 1L);

            var second = service.search(criteria(null, null, null, null, 2, 10), ACTOR);
            assertThat(ids(second.items())).isEmpty();

            var beyond = service.search(criteria(null, null, null, null, 9, 10), ACTOR);
            assertThat(beyond.total()).isEqualTo(4L);
            assertThat(beyond.items()).isEmpty();
        }
    }

    @Test
    void multipleConditionsAreAndedAndWildcardsMatchLiterally() {
        try (SqlSession session = sessions.openSession(false)) {
            AdminUserService service = service(session);
            var combined = service.search(criteria(null, null, "50%", "GAMMA", null, 1, 20), ACTOR);
            assertThat(combined.total()).isEqualTo(1L);
            assertThat(ids(combined.items())).containsExactly(3L);

            var byId = service.search(criteria("2", null, null, null, null, 1, 20), ACTOR);
            assertThat(ids(byId.items())).containsExactly(2L);

            var byPhone = service.search(criteria(null, MOBILE, null, null, null, 1, 20), ACTOR);
            assertThat(ids(byPhone.items())).containsExactly(1L);

            var noMatch = service.search(criteria(null, null, "100%", null, null, 1, 20), ACTOR);
            assertThat(noMatch.total()).isZero();
        }
    }

    @Test
    void selfServicePhoneUpdateKeepsTheAdminPhoneSearchAligned() {
        try (SqlSession session = sessions.openSession(false)) {
            var mapper = session.getMapper(SelfProfileMapper.class);
            AdminUserService service = service(session);

            assertThat(mapper.updateProfile(2L, "李四", "简介", "8613800138000", "8613800138000"))
                    .isEqualTo(1);
            session.commit();
            assertThat(mapper.find(2L).phone()).isEqualTo("8613800138000");
            assertThat(ids(service.search(criteria(null, "8613800138000", null, null, null, 1, 20),
                    ACTOR).items())).containsExactly(2L);

            assertThat(mapper.updateProfile(2L, "李四", null, null, null)).isEqualTo(1);
            session.commit();
            assertThat(mapper.find(2L).phone()).isNull();
            assertThat(service.search(criteria(null, "8613800138000", null, null, null, 1, 20),
                    ACTOR).items()).isEmpty();
        }
    }

    @Test
    void administratorsAreAbsentFromListsAndAllSingleTargetOperationsAre404() {
        try (SqlSession session = sessions.openSession(false)) {
            AdminUserService service = service(session);
            assertThat(service.search(criteria(null, null, null, null, 1, 20), ACTOR).items())
                    .extracting(UserListItem::id).doesNotContain(100L);
            assertThatThrownBy(() -> service.detail(100L)).isInstanceOf(UserNotFoundException.class);
            assertThatThrownBy(() -> service.detail(999L)).isInstanceOf(UserNotFoundException.class);
            assertThatThrownBy(() -> service.changeStatus(100L, "DISABLED", ACTOR))
                    .isInstanceOf(UserNotFoundException.class);
            assertThatThrownBy(() -> service.revealPhone(100L, "admin check", ACTOR))
                    .isInstanceOf(UserNotFoundException.class);
        }
    }

    @Test
    void concurrentRepeatedDisableProducesOneAuditRowAndOneEpochAdvance() throws Exception {
        resetStatus(1L, "normal", 0L);
        execute("DELETE FROM admin_user_audit");
        var start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> disableAfter(start, failure));
            var second = executor.submit(() -> disableAfter(start, failure));
            start.countDown();
            assertThat(first.get(60, TimeUnit.SECONDS)).isEqualTo("DISABLED");
            assertThat(second.get(60, TimeUnit.SECONDS)).isEqualTo("DISABLED");
            executor.shutdown();
        }
        assertThat(failure.get()).isNull();
        assertThat(queryLong("SELECT auth_epoch FROM user_account WHERE id = 1")).isEqualTo(1L);
        assertThat(queryLong("SELECT COUNT(*) FROM admin_user_audit WHERE targetId = 1 AND event = 'DISABLE'"))
                .isEqualTo(1L);
        assertThat(queryLong("SELECT COUNT(*) FROM admin_user_audit WHERE targetId = 1")).isEqualTo(1L);

        try (SqlSession session = sessions.openSession(false)) {
            AdminUserService service = service(session);
            service.changeStatus(1L, "DISABLED", ACTOR);
        }
        assertThat(queryLong("SELECT auth_epoch FROM user_account WHERE id = 1")).isEqualTo(1L);
        assertThat(queryLong("SELECT COUNT(*) FROM admin_user_audit WHERE targetId = 1")).isEqualTo(1L);
    }

    @Test
    void revealWritesAnAuditRowWhileListsNeverCarryTheFullPhone() throws Exception {
        resetStatus(1L, "normal", 0L);
        execute("DELETE FROM admin_user_audit");
        PhoneReveal reveal;
        try (SqlSession session = sessions.openSession(false)) {
            AdminUserService service = service(session);
            reveal = service.revealPhone(1L, "  核对订单  ", ACTOR);
            session.commit();
        }
        assertThat(reveal.phone()).isEqualTo(MOBILE);
        try (var connection = connect(); var statement = connection.createStatement();
             var rows = statement.executeQuery("""
                     SELECT event, outcome, reason, requestId FROM admin_user_audit WHERE targetId = 1
                     """)) {
            assertThat(rows.next()).isTrue();
            assertThat(List.of(rows.getString(1), rows.getString(2), rows.getString(3), rows.getString(4)))
                    .containsExactly("PHONE_REVEAL", "SUCCESS", "核对订单", "request-1");
            assertThat(rows.next()).isFalse();
        }

        try (SqlSession session = sessions.openSession(false)) {
            var page = service(session).search(criteria("1", null, null, null, 1, 20), ACTOR);
            assertThat(page.items()).hasSize(1);
            String masked = page.items().get(0).phoneMasked();
            assertThat(masked).isEqualTo("138" + "****" + "8000");
            assertThat(masked).doesNotContain("138" + "0013" + "8000");
        }

        PhoneReveal empty;
        try (SqlSession session = sessions.openSession(false)) {
            empty = service(session).revealPhone(2L, "no phone", ACTOR);
            session.commit();
        }
        assertThat(empty.phone()).isNull();
        assertThat(queryLong("SELECT COUNT(*) FROM admin_user_audit WHERE targetId = 2"))
                .isEqualTo(1L);
    }

    private static String disableAfter(CountDownLatch start, AtomicReference<Throwable> failure) {
        try (SqlSession session = sessions.openSession(false)) {
            start.await();
            var result = service(session).changeStatus(1L, "DISABLED", ACTOR);
            session.commit();
            return result.status().name();
        } catch (Throwable error) {
            failure.compareAndSet(null, error);
            return "FAILED";
        }
    }

    private static AdminUserService service(SqlSession session) {
        return new AdminUserService(
                new MybatisAdminUserRepository(session.getMapper(AdminUserMapper.class)),
                new MybatisAdminUserAudit(session.getMapper(AdminUserAuditMapper.class),
                        new DefaultIdentifierGenerator(0L, 0L)),
                entry -> { });
    }

    private static UserSearchCriteria criteria(String id, String phone, String nickname,
                                               String account, String status, Integer pageNum,
                                               Integer pageSize) {
        return UserSearchCriteria.from(new SearchUsersCommand(id, phone, nickname, account, status,
                pageNum, pageSize));
    }

    private static UserSearchCriteria criteria(String id, String phone, String nickname,
                                               String account, Integer pageNum, Integer pageSize) {
        return criteria(id, phone, nickname, account, null, pageNum, pageSize);
    }

    private static List<Long> ids(List<UserListItem> items) {
        return items.stream().map(UserListItem::id).toList();
    }

    private static void seed() throws SQLException {
        try (var connection = connect(); var statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO user_account (id, account, password_hash, role, status, auth_epoch,
                                              nickname, phone, phone_digits, created_at, updated_at)
                    VALUES (100, 'admin_boss', 'hash', 'admin', 'normal', 0, NULL, NULL, NULL,
                            '2026-01-01 00:00:00.000000', '2026-01-01 00:00:00.000000')
                    """);
            insertUser(statement, 1, "alpha_user", "张三", MOBILE, "2026-12-01 00:00:00.000000");
            insertUser(statement, 2, "beta_user", "李四", null, "2026-12-01 00:00:00.000000");
            insertUser(statement, 3, "gamma_user", "Abc_50%", OTHER_MOBILE, "2026-12-02 00:00:00.000000");
            insertUser(statement, 4, "zeta_user", null, null, "2026-12-02 00:00:00.000000");
        }
    }

    private static void insertUser(java.sql.Statement statement, long id, String account,
                                   String nickname, String phone, String createdAt) throws SQLException {
        try (var insert = statement.getConnection().prepareStatement("""
                INSERT INTO user_account (id, account, password_hash, role, status, auth_epoch,
                                          nickname, phone, phone_digits, created_at, updated_at)
                VALUES (?, ?, 'hash', 'user', 'normal', 0, ?, ?, ?, ?, ?)
                """)) {
            insert.setLong(1, id);
            insert.setString(2, account);
            insert.setString(3, nickname);
            insert.setString(4, phone);
            insert.setString(5, phone);
            insert.setString(6, createdAt);
            insert.setString(7, createdAt);
            assertThat(insert.executeUpdate()).isEqualTo(1);
        }
    }

    private static void resetStatus(long id, String status, long epoch) throws SQLException {
        execute("UPDATE user_account SET status = '" + status + "', auth_epoch = " + epoch + " WHERE id = " + id);
    }

    private static long queryLong(String sql) throws SQLException {
        try (var connection = connect(); var statement = connection.createStatement();
             var rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    private static void execute(String sql) throws SQLException {
        try (var connection = connect(); var statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(database.getJdbcUrl(), database.getUsername(),
                database.getPassword());
    }
}
