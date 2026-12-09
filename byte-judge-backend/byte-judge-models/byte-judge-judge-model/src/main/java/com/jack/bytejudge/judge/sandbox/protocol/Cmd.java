package com.jack.bytejudge.judge.sandbox.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One command of a go-judge {@code /run} request, carrying the argument vector, environment, the
 * files bound to the process, the resource limits and the files copied in or cached out.
 *
 * <p>Units follow the sandbox wire contract: {@code cpuLimit} and {@code clockLimit} are
 * nanoseconds, {@code memoryLimit} is bytes and {@code procLimit} is a process count. A {@code null}
 * limit means "no limit requested" and is omitted from the body rather than sent as zero, because
 * zero is a limit of zero in go-judge.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Cmd(
        @JsonProperty("args") List<String> args,
        @JsonProperty("env") List<String> env,
        @JsonProperty("files") List<CmdFile> files,
        @JsonProperty("cpuLimit") Long cpuLimit,
        @JsonProperty("memoryLimit") Long memoryLimit,
        @JsonProperty("clockLimit") Long clockLimit,
        @JsonProperty("procLimit") Long procLimit,
        @JsonProperty("copyIn") Map<String, CmdFile> copyIn,
        @JsonProperty("copyOutCached") List<String> copyOutCached) {

    public Cmd {
        Objects.requireNonNull(args, "args");
    }
}
