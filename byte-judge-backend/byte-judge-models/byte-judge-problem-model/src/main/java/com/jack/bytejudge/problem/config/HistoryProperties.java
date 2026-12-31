package com.jack.bytejudge.problem.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Fail-closed internal credentials for personal status and historical statement reads. */
@ConfigurationProperties(prefix = "byte-judge.history")
public record HistoryProperties(
        String practiceServiceName,
        String practiceCredential,
        String historicalServiceName,
        String historicalCredential) {
}
