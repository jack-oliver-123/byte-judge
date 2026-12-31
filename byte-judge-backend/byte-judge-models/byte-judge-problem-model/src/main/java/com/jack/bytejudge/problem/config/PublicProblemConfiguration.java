package com.jack.bytejudge.problem.config;

import com.jack.bytejudge.problem.access.application.PublicProblemService;
import com.jack.bytejudge.problem.access.application.port.PracticeStatusProvider;
import com.jack.bytejudge.problem.access.application.port.PublicProblemRepository;
import com.jack.bytejudge.problem.access.infrastructure.client.HttpPracticeStatusProvider;
import com.jack.bytejudge.problem.access.infrastructure.persistence.mapper.PublicProblemMapper;
import com.jack.bytejudge.problem.access.infrastructure.persistence.repository.MybatisPublicProblemRepository;
import com.jack.bytejudge.problem.access.interfaces.http.historical.HistoricalProblemGuard;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the C-side read slice over the immutable publication snapshot. */
@Configuration(proxyBeanMethods = false)
@MapperScan(basePackageClasses = PublicProblemMapper.class)
@EnableConfigurationProperties(HistoryProperties.class)
public class PublicProblemConfiguration {

    @Bean
    PublicProblemRepository publicProblemRepository(PublicProblemMapper mapper) {
        return new MybatisPublicProblemRepository(mapper);
    }

    @Bean
    PracticeStatusProvider practiceStatusProvider(
            org.springframework.cloud.client.loadbalancer.LoadBalancerClient loadBalancer,
            @org.springframework.beans.factory.annotation.Value(
                    "${byte-judge.history.practice-service-id:byte-judge-submission-model}") String serviceId,
            HistoryProperties properties) {
        return new HttpPracticeStatusProvider(loadBalancer, serviceId,
                properties.practiceServiceName(), properties.practiceCredential(),
                java.time.Duration.ofSeconds(5));
    }

    @Bean
    PublicProblemService publicProblemService(PublicProblemRepository problems,
                                              ProblemVersionRepository versions,
                                              ArtifactStore store,
                                              PracticeStatusProvider statuses) {
        return new PublicProblemService(problems, versions, store, statuses);
    }

    @Bean
    HistoricalProblemGuard historicalProblemGuard(HistoryProperties properties) {
        return new HistoricalProblemGuard(properties.historicalServiceName(),
                properties.historicalCredential());
    }
}
