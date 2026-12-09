package com.jack.bytejudge.problem.config;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.problem.admin.domain.repository.ProblemDraftRepository;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.domain.repository.ArtifactManifestRepository;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.publication.application.ProblemPublicationService;
import com.jack.bytejudge.problem.publication.application.ProblemVersionSnapshotService;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository;
import com.jack.bytejudge.problem.publication.application.port.PublicationUnitOfWork;
import com.jack.bytejudge.problem.publication.infrastructure.persistence.mapper.ProblemVersionMapper;
import com.jack.bytejudge.problem.publication.infrastructure.persistence.repository.MybatisProblemVersionRepository;
import com.jack.bytejudge.problem.publication.infrastructure.transaction.SpringPublicationUnitOfWork;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Assembly for publication (发布 / 下架). It wires the version repository and the service over the
 * existing draft, artifact, program, validation and audit ports, so the gate reads exactly the same
 * frozen input the validation wrote and nothing is re-implemented.
 */
@Configuration(proxyBeanMethods = false)
@MapperScan(basePackageClasses = ProblemVersionMapper.class)
public class ProblemPublicationConfiguration {

    @Bean
    ProblemVersionRepository problemVersionRepository(ProblemVersionMapper versions) {
        return new MybatisProblemVersionRepository(versions);
    }

    @Bean
    PublicationUnitOfWork publicationUnitOfWork(PlatformTransactionManager transactions) {
        return new SpringPublicationUnitOfWork(transactions);
    }

    @Bean
    ProblemPublicationService problemPublicationService(ProblemDraftRepository drafts,
            ArtifactManifestRepository manifests, DraftProgramRepository programs,
            ValidationRoundRepository rounds, ProblemVersionRepository versions,
            ProblemAudit audit, PublicationUnitOfWork unitOfWork, IdentifierGenerator identifiers) {
        return new ProblemPublicationService(drafts, manifests, programs, rounds, versions, audit,
                unitOfWork, identifiers);
    }

    /**
     * Read side of the snapshot: a published version is served from its own frozen content, with
     * the bytes resolved through the same content-addressed store the validation executor reads.
     */
    @Bean
    ProblemVersionSnapshotService problemVersionSnapshotService(ProblemVersionRepository versions,
            ArtifactManifestRepository manifests, DraftProgramRepository programs,
            ArtifactStore store) {
        return new ProblemVersionSnapshotService(versions, manifests, programs, store);
    }
}
