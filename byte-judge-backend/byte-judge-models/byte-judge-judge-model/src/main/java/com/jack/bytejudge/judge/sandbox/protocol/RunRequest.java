package com.jack.bytejudge.judge.sandbox.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * The body of {@code POST /run}. The sandbox answers with one result per command, in request order.
 *
 * <p>{@code requestId} is the correlation identifier the prototype attached to every request; it is
 * echoed in the sandbox log and is never used as a verdict input.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RunRequest(
        @JsonProperty("requestId") String requestId,
        @JsonProperty("cmd") List<Cmd> cmd) {
}
