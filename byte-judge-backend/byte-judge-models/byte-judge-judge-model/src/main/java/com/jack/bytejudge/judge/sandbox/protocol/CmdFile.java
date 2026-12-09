package com.jack.bytejudge.judge.sandbox.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One file in a go-judge command: either a file the sandbox must create for the command
 * ({@code content}), a file the command reads from the sandbox host ({@code src}), a file the
 * sandbox caches for the caller ({@code name} with an optional {@code max} byte cap), or a
 * previously cached file referenced by {@code fileId}.
 *
 * <p>Null fields are omitted from the wire body so the sandbox never receives an explicit
 * {@code null} where it expects an absent field. An empty {@code content} is still sent, because
 * empty stdin and "no stdin at all" are different requests.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CmdFile(
        @JsonProperty("src") String src,
        @JsonProperty("content") String content,
        @JsonProperty("name") String name,
        @JsonProperty("max") Long max,
        @JsonProperty("fileId") String fileId) {
}
