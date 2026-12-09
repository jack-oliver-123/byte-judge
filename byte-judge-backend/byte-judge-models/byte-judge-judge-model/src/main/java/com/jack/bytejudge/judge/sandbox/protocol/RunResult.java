package com.jack.bytejudge.judge.sandbox.protocol;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * The raw evidence go-judge reports for one command: the sandbox status, the exit status, the CPU
 * ({@code time}) and wall clock ({@code runTime}) nanoseconds, the peak memory bytes, the process
 * peak, the collected file contents, the identifiers of cached files and the failure details.
 *
 * <p>Nothing here is classified. {@code status} is the sandbox's own string and it does not follow
 * the verdict priority the specification requires, so this record stays a faithful snapshot; verdict
 * mapping and evidence re-classification belong to a later slice.
 *
 * <p>Absent fields stay {@code null} instead of being defaulted, and a collected file reported as
 * {@code null} keeps its {@code null} value, so a missing measurement is never read as a zero
 * measurement or as empty output.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RunResult(
        @JsonProperty("status") String status,
        @JsonProperty("exitStatus") Integer exitStatus,
        @JsonProperty("time") Long time,
        @JsonProperty("runTime") Long runTime,
        @JsonProperty("memory") Long memory,
        @JsonProperty("procPeak") Long procPeak,
        @JsonProperty("files") Map<String, String> files,
        @JsonProperty("fileIds") Map<String, String> fileIds,
        @JsonProperty("error") String error,
        @JsonProperty("fileError") List<FileError> fileError) {
}
