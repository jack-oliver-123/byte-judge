package com.jack.bytejudge.problem.config;

import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.validation.application.port.ValidationExecutor;
import com.jack.bytejudge.problem.validation.application.port.ValidationResultWriter;
import com.jack.bytejudge.problem.validation.infrastructure.client.JudgeProperties;
import com.jack.bytejudge.problem.validation.infrastructure.executor.HttpValidationExecutor;
import com.jack.bytejudge.problem.validation.infrastructure.executor.ManualValidationExecutor;
import com.jack.bytejudge.problem.validation.infrastructure.executor.UnavailableValidationExecutor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * The executor switch decides what production dispatch does, so it is checked directly: the default
 * stays "unavailable" (fail loudly), the test harness switch keeps precedence, and asking for the
 * remote executor without a usable credential fails at startup instead of at the first validation.
 */
class ValidationConfigurationTest {

    private static final String CREDENTIAL = "judge-test-credential-0123456789012345678901";

    private final ValidationConfiguration configuration = new ValidationConfiguration();
    private final ArtifactStore store = mock(ArtifactStore.class);
    private final LoadBalancerClient balancer = mock(LoadBalancerClient.class);

    @SuppressWarnings("unchecked")
    private final ObjectProvider<ValidationResultWriter> writer = mock(ObjectProvider.class);

    @Test
    void theDefaultAssemblyStillFailsLoudlyOnDispatch() {
        ValidationExecutor executor = assemble(false, "unavailable", CREDENTIAL);

        assertThat(executor).isInstanceOf(UnavailableValidationExecutor.class);
    }

    @Test
    void theHarnessSwitchKeepsPrecedenceOverTheRemoteExecutor() {
        ValidationExecutor executor = assemble(true, "remote", CREDENTIAL);

        assertThat(executor).isInstanceOf(ManualValidationExecutor.class);
    }

    @Test
    void theRemoteExecutorIsAssembledOnlyWhenExplicitlyConfigured() {
        ValidationExecutor executor = assemble(false, "remote", CREDENTIAL);

        assertThat(executor).isInstanceOf(HttpValidationExecutor.class);
    }

    @Test
    void aRemoteExecutorWithoutAUsableCredentialFailsAtStartup() {
        assertThatThrownBy(() -> assemble(false, "remote", ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("credential");
        assertThatThrownBy(() -> assemble(false, "remote", "${BYTE_JUDGE_INTERNAL_JUDGE_CREDENTIAL}"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("credential");
        assertThatThrownBy(() -> assemble(false, "remote", "too-short"))
                .isInstanceOf(IllegalStateException.class);
    }

    private ValidationExecutor assemble(boolean resultEndpointEnabled, String kind, String credential) {
        JudgeProperties properties = new JudgeProperties("byte-judge-judge-model", "problem",
                credential, Duration.ofSeconds(2), Duration.ofSeconds(300));
        return configuration.validationExecutor(resultEndpointEnabled, kind, store, writer, properties,
                balancer);
    }
}
