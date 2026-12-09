package com.jack.bytejudge.judge.sandbox.protocol;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * The body of {@code GET /version}: the sandbox build identity plus the capability flags it
 * advertises. The prototype recorded {@code procPeak}, {@code symlink}, {@code stream} and the
 * copy-out related flags as {@code true} on the pinned image, so the caller can check a capability
 * before relying on it instead of assuming it exists.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GoJudgeVersion(
        @JsonProperty("version") String version,
        @JsonProperty("buildVersion") String buildVersion,
        @JsonProperty("goVersion") String goVersion,
        @JsonProperty("platform") String platform,
        @JsonProperty("builtAt") String builtAt,
        @JsonProperty("capabilities") Map<String, Boolean> capabilities) {
}
