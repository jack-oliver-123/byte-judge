package com.jack.bytejudge.judge.sandbox;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The judge service must start and register with no sandbox running, so wiring the clients is
 * checked against a port that refuses connections: if constructing a client opened a connection,
 * this context would fail. Two clients are wired because compilation and a single test point need
 * different writable quotas (BR-05) and one go-judge instance serves one mount configuration.
 */
class SandboxConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(SandboxConfiguration.class);

    @Test
    void bothPoolsAreWiredWithTheDefaultsAndNoSandboxRunning() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasBean("compileSandbox");
            assertThat(context).hasBean("runSandbox");
            SandboxProperties properties = context.getBean(SandboxProperties.class);
            assertThat(properties.baseUrl()).isEqualTo(SandboxProperties.DEFAULT_BASE_URL);
            assertThat(properties.compileBaseUrl()).isEqualTo(SandboxProperties.DEFAULT_BASE_URL);
            assertThat(properties.runBaseUrl()).isEqualTo(SandboxProperties.DEFAULT_BASE_URL);
            assertThat(properties.poolsShareOneInstance()).isTrue();
        });
    }

    @Test
    void thePoolsAreWiredForDeploymentSpecificSandboxesThatAreNotListeningYet() throws IOException {
        int closedPort;
        try (ServerSocket probe = new ServerSocket(0)) {
            closedPort = probe.getLocalPort();
        }

        runner.withPropertyValues(
                        "byte-judge.sandbox.compile-base-url=http://127.0.0.1:" + closedPort,
                        "byte-judge.sandbox.run-base-url=http://127.0.0.1:" + (closedPort + 1))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean("compileSandbox", GoJudgeClient.class)).isNotNull();
                    assertThat(context.getBean("runSandbox", GoJudgeClient.class)).isNotNull();
                    SandboxProperties properties = context.getBean(SandboxProperties.class);
                    assertThat(properties.compileBaseUrl())
                            .isEqualTo(URI.create("http://127.0.0.1:" + closedPort));
                    assertThat(properties.runBaseUrl())
                            .isEqualTo(URI.create("http://127.0.0.1:" + (closedPort + 1)));
                    assertThat(properties.poolsShareOneInstance()).isFalse();
                });
    }
}
