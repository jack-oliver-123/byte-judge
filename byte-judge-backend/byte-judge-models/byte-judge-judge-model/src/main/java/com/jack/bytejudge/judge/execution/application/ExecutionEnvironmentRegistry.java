package com.jack.bytejudge.judge.execution.application;

import com.jack.bytejudge.judge.execution.domain.JudgeEnvironment;
import com.jack.bytejudge.judge.execution.domain.UnknownEnvironmentException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The environments this judge can actually run, keyed by the immutable identifier the problem
 * service froze into the validation digest.
 *
 * <p>An empty registry is a configuration error, not a "no environments yet" state: a judge that can
 * run nothing must fail at startup instead of accepting work and answering SE for every round.
 */
public final class ExecutionEnvironmentRegistry {

    private final Map<String, JudgeEnvironment> environments;

    public ExecutionEnvironmentRegistry(List<JudgeEnvironment> configured) {
        if (configured == null || configured.isEmpty()) {
            throw new IllegalStateException(
                    "byte-judge.execution.environments must define at least one runnable environment.");
        }
        Map<String, JudgeEnvironment> byId = new LinkedHashMap<>();
        for (JudgeEnvironment environment : configured) {
            if (byId.put(environment.id(), environment) != null) {
                throw new IllegalStateException(
                        "The language environment '" + environment.id() + "' is configured twice.");
            }
        }
        this.environments = Map.copyOf(byId);
    }

    /** @throws UnknownEnvironmentException when the identifier is not registered here */
    public JudgeEnvironment require(String environmentId) {
        JudgeEnvironment environment = environmentId == null ? null : environments.get(environmentId);
        if (environment == null) {
            throw new UnknownEnvironmentException(environmentId);
        }
        return environment;
    }

    /** The registered identifiers, for startup logging and diagnostics only. */
    public java.util.Set<String> identifiers() {
        return environments.keySet();
    }
}
