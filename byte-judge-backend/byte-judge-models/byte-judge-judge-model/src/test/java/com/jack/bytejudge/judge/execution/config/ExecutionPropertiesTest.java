package com.jack.bytejudge.judge.execution.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the two "must fail at startup" rules: an unset internal credential and an empty environment
 * registry. Both would otherwise let the judge accept work it cannot authenticate or cannot run, and
 * answer SE to every round after the fact.
 */
class ExecutionPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(EnableProperties.class);

    private static final String CREDENTIAL = "judge-test-credential-0123456789012345678901";

    @Test
    void aConfiguredJudgeStarts() {
        runner.withPropertyValues(environmentValues()).run(context -> {
            assertThat(context).hasNotFailed();
            ExecutionProperties properties = context.getBean(ExecutionProperties.class);
            assertThat(properties.internalServiceName()).isEqualTo("problem");
            assertThat(properties.maxRequestBytes()).isEqualTo(64L * 1024L * 1024L);
            assertThat(properties.environments()).hasSize(1);
            assertThat(properties.environments().get(0).runArgs(new com.jack.bytejudge.judge.execution
                    .domain.ResourceLimits(2000, 5000, 512)))
                    .containsExactly("/usr/lib/jvm/bin/java", "-Xmx384m", "-XX:+UseSerialGC", "Main");
        });
    }

    @Test
    void aMissingOrPlaceholderCredentialFailsClosed() {
        runner.withPropertyValues(environmentValues()).withPropertyValues(
                        "byte-judge.execution.internal-credential=${BYTE_JUDGE_INTERNAL_JUDGE_CREDENTIAL}")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .hasMessageContaining("internal-credential");
                });
        runner.withPropertyValues(environmentValues())
                .withPropertyValues("byte-judge.execution.internal-credential=short")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .hasMessageContaining("internal-credential");
                });
    }

    @Test
    void anEmptyEnvironmentRegistryFailsClosed() {
        runner.withPropertyValues("byte-judge.execution.internal-credential=" + CREDENTIAL)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .hasMessageContaining("environments");
                });
    }

    @Test
    void anEnvironmentWithoutAnAbsoluteCompilerPathFailsClosed() {
        runner.withPropertyValues(environmentValues())
                .withPropertyValues("byte-judge.execution.environments[0].javac-path=javac")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .hasMessageContaining("absolute path");
                });
    }

    private static String[] environmentValues() {
        return new String[]{
                "byte-judge.execution.internal-credential=" + CREDENTIAL,
                "byte-judge.execution.environments[0].id=java21-test",
                "byte-judge.execution.environments[0].javac-path=/usr/lib/jvm/bin/javac",
                "byte-judge.execution.environments[0].java-path=/usr/lib/jvm/bin/java",
                "byte-judge.execution.environments[0].source-file-name=Main.java",
                "byte-judge.execution.environments[0].main-class=Main",
                "byte-judge.execution.environments[0].extra-jvm-flags[0]=-XX:+UseSerialGC"
        };
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ExecutionProperties.class)
    static class EnableProperties {
    }
}
