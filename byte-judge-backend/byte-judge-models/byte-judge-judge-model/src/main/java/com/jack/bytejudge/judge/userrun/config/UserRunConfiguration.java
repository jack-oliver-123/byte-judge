package com.jack.bytejudge.judge.userrun.config;

import com.jack.bytejudge.judge.execution.application.ExecutionEnvironmentRegistry;
import com.jack.bytejudge.judge.execution.domain.VerdictClassifier;
import com.jack.bytejudge.judge.sandbox.GoJudgeClient;
import com.jack.bytejudge.judge.userrun.application.UserRunExecutionService;
import com.jack.bytejudge.judge.userrun.application.UserRunRequestMapper;
import com.jack.bytejudge.judge.userrun.interfaces.http.UserRunGuard;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wiring for the user-run contract. It deliberately does not share the publish-validation guard:
 * the submission service has its own high-entropy identity, and one caller cannot reach the other's
 * endpoint. Both endpoints share only the sandbox clients, the environment registry and the frozen
 * internal request filter (already mapped to /internal/v1/* by ExecutionConfiguration).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(UserRunProperties.class)
public class UserRunConfiguration {

    @Bean
    UserRunGuard userRunGuard(UserRunProperties properties) {
        return new UserRunGuard(properties.serviceName(), properties.credential());
    }

    @Bean
    UserRunRequestMapper userRunRequestMapper() {
        return new UserRunRequestMapper();
    }

    @Bean
    UserRunExecutionService userRunExecutionService(
            @Qualifier("compileSandbox") GoJudgeClient compileSandbox,
            @Qualifier("runSandbox") GoJudgeClient runSandbox,
            ExecutionEnvironmentRegistry environments, VerdictClassifier classifier) {
        return new UserRunExecutionService(compileSandbox, runSandbox, environments, classifier);
    }
}
