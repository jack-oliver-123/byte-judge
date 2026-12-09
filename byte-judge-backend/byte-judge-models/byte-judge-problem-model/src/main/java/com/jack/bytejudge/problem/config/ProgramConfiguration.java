package com.jack.bytejudge.problem.config;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.application.port.RevisionCheckedDraftMutation;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.program.application.DraftProgramService;
import com.jack.bytejudge.problem.program.application.ProgramCatalog;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.program.infrastructure.persistence.mapper.ProblemDraftProgramMapper;
import com.jack.bytejudge.problem.program.infrastructure.persistence.repository.MybatisDraftProgramRepository;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Assembly for the validation-program feature. The bytes are stored through the existing
 * content-addressed {@link ArtifactStore}, so this feature adds no second storage implementation;
 * the write protocol is the shared {@link RevisionCheckedDraftMutation}.
 */
@Configuration(proxyBeanMethods = false)
@MapperScan(basePackageClasses = ProblemDraftProgramMapper.class)
public class ProgramConfiguration {

    @Bean
    DraftProgramRepository draftProgramRepository(ProblemDraftProgramMapper mapper,
                                                 IdentifierGenerator identifiers) {
        return new MybatisDraftProgramRepository(mapper, identifiers);
    }

    @Bean
    DraftProgramService draftProgramService(ArtifactStore store, DraftProgramRepository programs,
                                           RevisionCheckedDraftMutation mutations,
                                           ProblemAudit audit) {
        return new DraftProgramService(store, programs, mutations, audit);
    }

    @Bean
    ProgramCatalog programCatalog(DraftProgramRepository programs) {
        return new ProgramCatalog(programs);
    }
}
