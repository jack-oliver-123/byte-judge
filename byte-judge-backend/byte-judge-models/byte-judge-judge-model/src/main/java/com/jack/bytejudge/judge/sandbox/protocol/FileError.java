package com.jack.bytejudge.judge.sandbox.protocol;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One entry of a go-judge {@code fileError} array, describing a file the sandbox could not collect.
 *
 * <p>{@code type} is the machine-readable reason; {@code CollectSizeExceeded} is the one the
 * prototype observed for output-limit evidence. It is exposed raw here: mapping it to a verdict is
 * not this layer's job.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FileError(
        @JsonProperty("name") String name,
        @JsonProperty("type") String type,
        @JsonProperty("message") String message) {
}
