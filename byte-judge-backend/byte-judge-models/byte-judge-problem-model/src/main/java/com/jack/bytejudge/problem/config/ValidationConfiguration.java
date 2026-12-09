package com.jack.bytejudge.problem.config;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.problem.admin.domain.repository.ProblemDraftRepository;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.domain.repository.ArtifactManifestRepository;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.validation.application.ValidationInvalidationService;
import com.jack.bytejudge.problem.validation.application.ValidationService;
import com.jack.bytejudge.problem.validation.application.port.DraftValidationInvalidator;
import com.jack.bytejudge.problem.validation.application.port.ValidationExecutor;
import com.jack.bytejudge.problem.validation.application.port.ValidationResultWriter;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository;
import com.jack.bytejudge.problem.validation.application.port.ValidationUnitOfWork;
import com.jack.bytejudge.problem.validation.infrastructure.client.JudgeExecutionClient;
import com.jack.bytejudge.problem.validation.infrastructure.client.JudgeProperties;
import com.jack.bytejudge.problem.validation.infrastructure.executor.HttpValidationExecutor;
import com.jack.bytejudge.problem.validation.infrastructure.executor.ManualValidationExecutor;
import com.jack.bytejudge.problem.validation.infrastructure.executor.SpringValidationUnitOfWork;
import com.jack.bytejudge.problem.validation.infrastructure.executor.UnavailableValidationExecutor;
import com.jack.bytejudge.problem.validation.infrastructure.persistence.mapper.ProblemValidationCaseResultMapper;
import com.jack.bytejudge.problem.validation.infrastructure.persistence.mapper.ProblemValidationRoundMapper;
import com.jack.bytejudge.problem.validation.infrastructure.persistence.repository.MybatisValidationRoundRepository;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Assembly for the validation feature.
 *
 * <p>Three executors can be assembled, chosen by configuration only:
 *
 * <ul>
 *   <li>{@code unavailable} (default): dispatch fails loudly, which is the pre-execution behaviour;
 *   <li>{@code remote}: {@link HttpValidationExecutor} calls the judge service and writes the result
 *       back through {@link ValidationService};
 *   <li>{@code manual}: the test harness, selected by the gated result endpoint switch, where the
 *       {@code PUT .../result} endpoint plays the executor's role.
 * </ul>
 *
 * <p>The result endpoint switch keeps precedence so an existing harness keeps working unchanged.
 */
@Configuration(proxyBeanMethods = false)
@MapperScan(basePackageClasses = ProblemValidationRoundMapper.class)
@EnableConfigurationProperties(JudgeProperties.class)
public class ValidationConfiguration {

    @Bean
    ValidationRoundRepository validationRoundRepository(ProblemValidationRoundMapper rounds,
            ProblemValidationCaseResultMapper cases, IdentifierGenerator identifiers) {
        return new MybatisValidationRoundRepository(rounds, cases, identifiers);
    }

    @Bean
    ValidationUnitOfWork validationUnitOfWork(PlatformTransactionManager transactions) {
        return new SpringValidationUnitOfWork(transactions);
    }

    @Bean
    DraftValidationInvalidator draftValidationInvalidator(ValidationRoundRepository rounds,
            ValidationUnitOfWork unitOfWork, ProblemAudit audit) {
        return new ValidationInvalidationService(rounds, unitOfWork, audit);
    }

    @Bean
    ValidationService validationService(ProblemDraftRepository drafts,
            ArtifactManifestRepository manifests, DraftProgramRepository programs,
            ValidationRoundRepository rounds, ValidationExecutor executor,
            ValidationUnitOfWork unitOfWork, ProblemAudit audit, IdentifierGenerator identifiers) {
        return new ValidationService(drafts, manifests, programs, rounds, executor, unitOfWork,
                audit, identifiers);
    }

    /**
     * The writer is resolved lazily: {@link ValidationService} needs the executor, and the remote
     * executor writes back through {@link ValidationService}, so resolving it eagerly would create a
     * cycle between the two beans.
     */
    @Bean
    ValidationExecutor validationExecutor(
            @Value("${byte-judge.validation.result-endpoint-enabled:false}") boolean resultEndpointEnabled,
            @Value("${byte-judge.validation.executor:unavailable}") String executorKind,
            ArtifactStore artifacts, ObjectProvider<ValidationResultWriter> results,
            JudgeProperties judgeProperties, LoadBalancerClient loadBalancer) {
        if (resultEndpointEnabled) {
            return new ManualValidationExecutor();
        }
        if ("remote".equalsIgnoreCase(executorKind)) {
            ValidationResultWriter writer = command -> results.getObject().writeResult(command);
            JudgeExecutionClient judge = new JudgeExecutionClient(loadBalancer, judgeProperties,
                    judgeProperties.caller(), judgeProperties.credential());
            return new HttpValidationExecutor(artifacts, judge, writer);
        }
        return new UnavailableValidationExecutor();
    }
}
