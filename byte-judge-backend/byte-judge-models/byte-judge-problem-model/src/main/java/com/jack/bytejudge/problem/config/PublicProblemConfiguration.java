package com.jack.bytejudge.problem.config;

import com.jack.bytejudge.problem.access.application.PublicProblemService;
import com.jack.bytejudge.problem.access.application.port.PublicProblemRepository;
import com.jack.bytejudge.problem.access.infrastructure.persistence.mapper.PublicProblemMapper;
import com.jack.bytejudge.problem.access.infrastructure.persistence.repository.MybatisPublicProblemRepository;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the anonymous C-side read slice over the immutable publication snapshot. */
@Configuration(proxyBeanMethods = false)
@MapperScan(basePackageClasses = PublicProblemMapper.class)
public class PublicProblemConfiguration {

    @Bean
    PublicProblemRepository publicProblemRepository(PublicProblemMapper mapper) {
        return new MybatisPublicProblemRepository(mapper);
    }

    @Bean
    PublicProblemService publicProblemService(PublicProblemRepository problems,
                                              ProblemVersionRepository versions,
                                              ArtifactStore store) {
        return new PublicProblemService(problems, versions, store);
    }
}
