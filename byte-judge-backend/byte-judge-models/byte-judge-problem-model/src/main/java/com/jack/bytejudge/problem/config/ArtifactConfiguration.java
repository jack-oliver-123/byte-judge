package com.jack.bytejudge.problem.config;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.problem.artifact.application.ArtifactCatalog;
import com.jack.bytejudge.problem.artifact.application.ArtifactMaintenanceService;
import com.jack.bytejudge.problem.artifact.application.ArtifactRegistrationService;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactUnitOfWork;
import com.jack.bytejudge.problem.artifact.application.port.DraftArtifactSeam;
import com.jack.bytejudge.problem.artifact.domain.repository.ArtifactManifestRepository;
import com.jack.bytejudge.problem.artifact.infrastructure.persistence.SpringArtifactUnitOfWork;
import com.jack.bytejudge.problem.artifact.infrastructure.persistence.mapper.ProblemArtifactMapper;
import com.jack.bytejudge.problem.artifact.infrastructure.persistence.repository.MybatisArtifactManifestRepository;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.validation.application.port.DraftValidationInvalidator;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Assembly for the artifact feature: persistence adapters, the draft seam and the use cases. */
@Configuration(proxyBeanMethods = false)
@MapperScan(basePackageClasses = ProblemArtifactMapper.class)
public class ArtifactConfiguration {

    @Bean
    ArtifactManifestRepository artifactManifestRepository(ProblemArtifactMapper mapper,
                                                          IdentifierGenerator identifiers) {
        return new MybatisArtifactManifestRepository(mapper, identifiers);
    }

    @Bean
    ArtifactUnitOfWork artifactUnitOfWork(PlatformTransactionManager transactions) {
        return new SpringArtifactUnitOfWork(new TransactionTemplate(transactions));
    }

    @Bean
    ArtifactRegistrationService artifactRegistrationService(ArtifactStore store,
                                                            ArtifactManifestRepository manifests,
                                                            DraftArtifactSeam drafts, ProblemAudit audit,
                                                            ArtifactUnitOfWork unitOfWork,
                                                            DraftValidationInvalidator invalidator) {
        return new ArtifactRegistrationService(store, manifests, drafts, audit, unitOfWork,
                invalidator);
    }

    @Bean
    ArtifactMaintenanceService artifactMaintenanceService(ArtifactStore store,
                                                          ArtifactManifestRepository manifests,
                                                          DraftArtifactSeam drafts,
                                                          ProblemAudit audit,
                                                          ArtifactUnitOfWork unitOfWork,
                                                          DraftValidationInvalidator invalidator) {
        return new ArtifactMaintenanceService(store, manifests, drafts, audit, unitOfWork,
                invalidator);
    }

    @Bean
    ArtifactCatalog artifactCatalog(ArtifactManifestRepository manifests) {
        return new ArtifactCatalog(manifests);
    }
}
