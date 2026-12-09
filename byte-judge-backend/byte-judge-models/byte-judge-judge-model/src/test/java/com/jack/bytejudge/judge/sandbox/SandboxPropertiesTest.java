package com.jack.bytejudge.judge.sandbox;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Guards the sandbox defaults that let the judge service start with no sandbox running. */
class SandboxPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(EnableProperties.class);

    @Test
    void theDefaultsPointAtTheLocalSandboxWithBoundedTimeouts() {
        runner.run(context -> {
            SandboxProperties properties = context.getBean(SandboxProperties.class);
            assertThat(properties.baseUrl()).isEqualTo(URI.create("http://127.0.0.1:5050"));
            assertThat(properties.compileBaseUrl()).isEqualTo(URI.create("http://127.0.0.1:5050"));
            assertThat(properties.runBaseUrl()).isEqualTo(URI.create("http://127.0.0.1:5050"));
            assertThat(properties.connectTimeout()).isEqualTo(Duration.ofSeconds(2));
            assertThat(properties.readTimeout()).isEqualTo(Duration.ofSeconds(60));
        });
    }

    @Test
    void deploymentValuesReplaceEveryDefault() {
        runner.withPropertyValues(
                        "byte-judge.sandbox.base-url=http://127.0.0.1:15059",
                        "byte-judge.sandbox.compile-base-url=http://127.0.0.1:15060",
                        "byte-judge.sandbox.run-base-url=http://127.0.0.1:15061",
                        "byte-judge.sandbox.connect-timeout=500ms",
                        "byte-judge.sandbox.read-timeout=45s")
                .run(context -> {
                    SandboxProperties properties = context.getBean(SandboxProperties.class);
                    assertThat(properties.compileBaseUrl())
                            .isEqualTo(URI.create("http://127.0.0.1:15060"));
                    assertThat(properties.runBaseUrl())
                            .isEqualTo(URI.create("http://127.0.0.1:15061"));
                    assertThat(properties.connectTimeout()).isEqualTo(Duration.ofMillis(500));
                    assertThat(properties.readTimeout()).isEqualTo(Duration.ofSeconds(45));
                });
    }

    @Test
    void aPoolUrlThatIsNotHttpFailsClosed() {
        runner.withPropertyValues("byte-judge.sandbox.run-base-url=ftp://127.0.0.1:5050")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("run-base-url must be an absolute http(s) URL");
                });
    }

    @Test
    void aNonPositiveTimeoutFailsClosed() {
        runner.withPropertyValues("byte-judge.sandbox.read-timeout=0s")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("read-timeout must be positive");
                });
    }

    @Test
    void theServiceConfigurationFileDeclaresEverySandboxKey() throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        assertThat(sources).isNotEmpty();
        PropertySource<?> application = sources.get(0);
        assertThat(application.getProperty("byte-judge.sandbox.base-url").toString())
                .contains("127.0.0.1:5050");
        assertThat(application.getProperty("byte-judge.sandbox.compile-base-url").toString())
                .contains("BYTE_JUDGE_SANDBOX_COMPILE_BASE_URL");
        assertThat(application.getProperty("byte-judge.sandbox.run-base-url").toString())
                .contains("BYTE_JUDGE_SANDBOX_RUN_BASE_URL");
        assertThat(application.getProperty("byte-judge.sandbox.connect-timeout").toString())
                .contains("2s");
        assertThat(application.getProperty("byte-judge.sandbox.read-timeout").toString())
                .contains("60s");
        assertThat(application.getProperty("byte-judge.execution.internal-credential").toString())
                .contains("BYTE_JUDGE_INTERNAL_JUDGE_CREDENTIAL");
        assertThat(application.getProperty("byte-judge.execution.environments[0].id").toString())
                .contains("BYTE_JUDGE_JAVA21_ENVIRONMENT_ID");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(SandboxProperties.class)
    static class EnableProperties {
    }
}
