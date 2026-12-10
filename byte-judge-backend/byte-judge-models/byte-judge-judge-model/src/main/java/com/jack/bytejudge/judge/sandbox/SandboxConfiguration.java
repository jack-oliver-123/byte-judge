package com.jack.bytejudge.judge.sandbox;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the two go-judge clients the judge service needs: one compile pool and one run pool.
 *
 * <p>Building a bean opens no connection, so the service starts and registers with no sandbox
 * running. The failure appears on the first real call as a {@link SandboxException} instead of
 * turning a missing sandbox into a startup failure or a silent fallback.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SandboxProperties.class)
public class SandboxConfiguration {

    /** Compile pool: the instance mounted with the 256 MiB / 4096 file writable quota. */
    @Bean
    @Qualifier("compileSandbox")
    GoJudgeClient compileSandbox(SandboxProperties properties) {
        return new HttpGoJudgeClient(properties.compileBaseUrl(), properties.connectTimeout(),
                properties.readTimeout());
    }

    /** Run pool: the instance mounted with the 64 MiB / 1024 file writable quota. */
    @Bean
    @Qualifier("runSandbox")
    GoJudgeClient runSandbox(SandboxProperties properties) {
        return new HttpGoJudgeClient(properties.runBaseUrl(), properties.connectTimeout(),
                properties.readTimeout());
    }
}
