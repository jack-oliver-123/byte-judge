package com.jack.bytejudge.problem.program.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.problem.program.domain.ProgramSlotOccupiedException;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository.NewProgram;
import com.jack.bytejudge.problem.program.infrastructure.persistence.mapper.ProblemDraftProgramMapper;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the adapter's SQL against a real MySQL so the record mapping, the unique slot key and the
 * duplicate-key translation are verified rather than assumed. MyBatis is bootstrapped directly:
 * the mapper uses plain annotations, and this keeps the test independent of Nacos and the rest of
 * the Spring context.
 */
class MybatisDraftProgramRepositoryTest {
    private static final String DIGEST_A = "a".repeat(64);
    private static final String DIGEST_B = "b".repeat(64);

    @Test
    void oneProgramPerLanguageIsInsertedFoundReplacedAndDeleted() {
        try (var database = new MySQLContainer(DockerImageName.parse("mysql:8.4.13"))) {
            database.start();
            Flyway.configure()
                    .dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword())
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            var repository = repository(database);

            assertThat(repository.insert(new NewProgram(41L, ValidationLanguage.JAVA_21, DIGEST_A,
                    12L, "Validation.java", 21L))).isEqualTo(31L);
            assertThat(repository.find(41L, ValidationLanguage.JAVA_21)).get().satisfies(program -> {
                assertThat(program.id()).isEqualTo(31L);
                assertThat(program.draftId()).isEqualTo(41L);
                assertThat(program.language()).isEqualTo(ValidationLanguage.JAVA_21);
                assertThat(program.contentDigest()).isEqualTo(DIGEST_A);
                assertThat(program.byteSize()).isEqualTo(12L);
                assertThat(program.fileName()).isEqualTo("Validation.java");
                // Projected for the editor; the exact instant is the database clock's.
                assertThat(program.updatedAt()).isNotNull();
            });
            assertThat(repository.find(42L, ValidationLanguage.JAVA_21)).isEmpty();
            assertThat(repository.findByDraftId(41L)).hasSize(1);
            assertThat(repository.findByDraftId(42L)).isEmpty();

            // The unique slot key turns a second registration into the same explicit rejection the
            // application pre-check raises, never a silent replacement.
            assertThatThrownBy(() -> repository.insert(new NewProgram(41L, ValidationLanguage.JAVA_21,
                    DIGEST_B, 20L, "Other.java", 21L)))
                    .isInstanceOf(ProgramSlotOccupiedException.class);

            assertThat(repository.replaceContent(41L, ValidationLanguage.JAVA_21, DIGEST_B, 20L,
                    "Rewritten.java", 22L)).isTrue();
            assertThat(repository.find(41L, ValidationLanguage.JAVA_21)).get().satisfies(program -> {
                assertThat(program.contentDigest()).isEqualTo(DIGEST_B);
                assertThat(program.byteSize()).isEqualTo(20L);
                assertThat(program.fileName()).isEqualTo("Rewritten.java");
            });
            assertThat(repository.replaceContent(42L, ValidationLanguage.JAVA_21, DIGEST_B, 20L,
                    "Rewritten.java", 22L)).isFalse();

            assertThat(repository.delete(41L, ValidationLanguage.JAVA_21)).isTrue();
            assertThat(repository.delete(41L, ValidationLanguage.JAVA_21)).isFalse();
            assertThat(repository.find(41L, ValidationLanguage.JAVA_21)).isEmpty();
            assertThat(repository.findByDraftId(41L)).isEmpty();

            // The freed slot accepts the same content again with a new row identity.
            assertThat(repository.insert(new NewProgram(41L, ValidationLanguage.JAVA_21, DIGEST_A,
                    12L, "Validation.java", 21L))).isEqualTo(31L);
        }
    }

    private static MybatisDraftProgramRepository repository(MySQLContainer database) {
        var dataSource = new UnpooledDataSource("com.mysql.cj.jdbc.Driver", database.getJdbcUrl(),
                database.getUsername(), database.getPassword());
        var environment = new Environment("test", new JdbcTransactionFactory(), dataSource);
        var configuration = new Configuration(environment);
        configuration.addMapper(ProblemDraftProgramMapper.class);
        var template = new SqlSessionTemplate(new SqlSessionFactoryBuilder().build(configuration));
        return new MybatisDraftProgramRepository(template.getMapper(ProblemDraftProgramMapper.class),
                new FixedIdentifiers());
    }

    private static final class FixedIdentifiers implements IdentifierGenerator {
        @Override
        public Number nextId(Object entity) {
            return 31L;
        }
    }
}
