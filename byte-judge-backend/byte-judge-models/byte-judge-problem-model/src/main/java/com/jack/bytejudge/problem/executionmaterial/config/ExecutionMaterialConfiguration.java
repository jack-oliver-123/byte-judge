package com.jack.bytejudge.problem.executionmaterial.config;

import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.executionmaterial.application.ExecutionMaterialService;
import com.jack.bytejudge.problem.executionmaterial.interfaces.http.ExecutionMaterialGuard;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ExecutionMaterialConfiguration {

    @Bean
    ExecutionMaterialGuard executionMaterialGuard(
            @Value("${byte-judge.execution-material.service-name}") String serviceName,
            @Value("${byte-judge.execution-material.credential}") String credential) {
        return new ExecutionMaterialGuard(serviceName, credential);
    }

    @Bean
    ExecutionMaterialService executionMaterialService(ProblemVersionRepository versions,
                                                      ArtifactStore store) {
        return new ExecutionMaterialService(versions, store);
    }
}
