package com.jack.bytejudge.problem.config;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.problem.admin.domain.repository.ProblemDraftRepository;
import com.jack.bytejudge.problem.artifact.domain.repository.ArtifactManifestRepository;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.validation.application.ValidationInvalidationService;
import com.jack.bytejudge.problem.validation.application.ValidationService;
import com.jack.bytejudge.problem.validation.application.port.DraftValidationInvalidator;
import com.jack.bytejudge.problem.validation.application.port.ValidationExecutor;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository;
import com.jack.bytejudge.problem.validation.application.port.ValidationUnitOfWork;
import com.jack.bytejudge.problem.validation.infrastructure.executor.ManualValidationExecutor;
import com.jack.bytejudge.problem.validation.infrastructure.executor.SpringValidationUnitOfWork;
import com.jack.bytejudge.problem.validation.infrastructure.executor.UnavailableValidationExecutor;
import com.jack.bytejudge.problem.validation.infrastructure.persistence.mapper.ProblemValidationCaseResultMapper;
import com.jack.bytejudge.problem.validation.infrastructure.persistence.mapper.ProblemValidationRoundMapper;
import com.jack.bytejudge.problem.validation.infrastructure.persistence.repository.MybatisValidationRoundRepository;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Assembly for the validation feature. Production has no execution implementation: dispatch fails
 * loudly. The manual executor and the gated PUT result controller exist only when the explicitly
 * disabled-by-default result endpoint switch is turned on (test harness).
 */
@Configuration(proxyBeanMethods = false)
@MapperScan(basePackageClasses = ProblemValidationRoundMapper.class)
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

    @Bean
    ValidationExecutor validationExecutor(
            @Value("${byte-judge.validation.result-endpoint-enabled:false}") boolean resultEndpointEnabled) {
        return resultEndpointEnabled ? new ManualValidationExecutor()
                : new UnavailableValidationExecutor();
    }
}
