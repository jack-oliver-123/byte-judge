package com.jack.bytejudge.submission.submission.history.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Internal credentials required for C-side personal practice status and historical statements. */
@ConfigurationProperties(prefix = "byte-judge.history")
public record HistoryProperties(
        String practiceServiceName,
        String practiceCredential,
        String historicalServiceName,
        String historicalCredential) {
}
