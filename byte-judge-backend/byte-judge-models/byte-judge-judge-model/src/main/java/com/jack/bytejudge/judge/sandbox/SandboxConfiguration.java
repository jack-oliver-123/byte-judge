package com.jack.bytejudge.judge.sandbox;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the go-judge client for the judge service.
 *
 * <p>Building the bean opens no connection, so the service starts and registers with no sandbox
 * running. The failure appears on the first real call as a {@link SandboxException} instead of
 * turning a missing sandbox into a startup failure or a silent fallback.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SandboxProperties.class)
public class SandboxConfiguration {

    @Bean
    GoJudgeClient goJudgeClient(SandboxProperties properties) {
        return new HttpGoJudgeClient(properties.baseUrl(), properties.connectTimeout(),
                properties.readTimeout());
    }
}
