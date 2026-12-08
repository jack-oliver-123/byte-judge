package com.jack.bytejudge.judge.sandbox;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The judge service must start and register with no sandbox running, so wiring the client is
 * checked against a port that refuses connections: if constructing the client opened a connection,
 * this context would fail.
 */
class SandboxConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(SandboxConfiguration.class);

    @Test
    void theClientIsWiredWithTheDefaultsAndNoSandboxRunning() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(GoJudgeClient.class);
            SandboxProperties properties = context.getBean(SandboxProperties.class);
            assertThat(properties.baseUrl()).isEqualTo(SandboxProperties.DEFAULT_BASE_URL);
        });
    }

    @Test
    void theClientIsWiredForADeploymentSpecificSandboxThatIsNotListeningYet() throws IOException {
        int closedPort;
        try (ServerSocket probe = new ServerSocket(0)) {
            closedPort = probe.getLocalPort();
        }

        runner.withPropertyValues("byte-judge.sandbox.base-url=http://127.0.0.1:" + closedPort)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(GoJudgeClient.class);
                    assertThat(context.getBean(SandboxProperties.class).baseUrl())
                            .isEqualTo(URI.create("http://127.0.0.1:" + closedPort));
                });
    }
}
