package com.jack.bytejudge.judge.execution.config;

import com.jack.bytejudge.judge.execution.application.ExecutionEnvironmentRegistry;
import com.jack.bytejudge.judge.execution.application.ExecutionRequestMapper;
import com.jack.bytejudge.judge.execution.application.ValidationExecutionService;
import com.jack.bytejudge.judge.execution.domain.VerdictClassifier;
import com.jack.bytejudge.judge.execution.interfaces.http.InternalCallGuard;
import com.jack.bytejudge.judge.execution.interfaces.http.InternalRequestFilter;
import com.jack.bytejudge.judge.sandbox.GoJudgeClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

/**
 * Assembly of the internal execution endpoint. Every collaborator is validated here, at startup:
 * a missing credential, an empty environment registry or an unresolvable sandbox URL stops the
 * service instead of producing rounds that fail for configuration reasons after the fact.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ExecutionProperties.class)
public class ExecutionConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(ExecutionConfiguration.class);

    @Bean
    ExecutionEnvironmentRegistry executionEnvironmentRegistry(ExecutionProperties properties) {
        ExecutionEnvironmentRegistry registry =
                new ExecutionEnvironmentRegistry(properties.environments());
        LOG.info("judge execution environments: {}", registry.identifiers());
        return registry;
    }

    @Bean
    VerdictClassifier verdictClassifier() {
        return new VerdictClassifier();
    }

    @Bean
    ExecutionRequestMapper executionRequestMapper(ExecutionProperties properties) {
        return new ExecutionRequestMapper(properties.maxRequestBytes());
    }

    @Bean
    ValidationExecutionService validationExecutionService(
            @Qualifier("compileSandbox") GoJudgeClient compileSandbox,
            @Qualifier("runSandbox") GoJudgeClient runSandbox,
            ExecutionEnvironmentRegistry environments, VerdictClassifier classifier) {
        return new ValidationExecutionService(compileSandbox, runSandbox, environments, classifier);
    }

    @Bean
    InternalCallGuard internalCallGuard(ExecutionProperties properties) {
        return new InternalCallGuard(
                Map.of(properties.internalServiceName(), properties.internalCredential()));
    }

    @Bean
    FilterRegistrationBean<InternalRequestFilter> internalRequestFilter() {
        FilterRegistrationBean<InternalRequestFilter> registration =
                new FilterRegistrationBean<>(new InternalRequestFilter());
        registration.addUrlPatterns("/internal/v1/*");
        registration.setOrder(0);
        return registration;
    }
}
