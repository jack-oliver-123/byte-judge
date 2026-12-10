package com.jack.bytejudge.judge.execution.domain;

import com.jack.bytejudge.judge.sandbox.protocol.FileError;
import com.jack.bytejudge.judge.sandbox.protocol.RunResult;

import java.util.List;

/**
 * BR-04 classification of one sandbox result.
 *
 * <p>go-judge's own {@code status} does not follow the BR-04 priority: when a program overruns the
 * output limit and the wall clock at the same time the raw status is {@code Time Limit Exceeded},
 * while the {@code fileError} array still carries {@code CollectSizeExceeded}. The status is
 * therefore never passed through; it is one piece of evidence among memory, output, time and exit
 * evidence, and the verdict is chosen in the frozen order MLE &gt; OLE &gt; TLE &gt; RE &gt; WA after
 * real infrastructure failures have been separated out as SE.
 *
 * <p>A non-zero exit status alone never means MLE, and a missing compiler never means CE: both would
 * blame the user for a platform condition.
 */
public final class VerdictClassifier {

    /** BR-05: stdout and stderr are limited to 1 MiB each, and hitting the limit exactly is allowed. */
    public static final long OUTPUT_LIMIT_BYTES = 1_048_576L;
    /** BR-05: the run environment may hold at most 128 processes/threads. */
    public static final long PROC_LIMIT = 128L;

    private static final String ACCEPTED = "Accepted";
    private static final String INTERNAL_ERROR = "Internal Error";
    private static final String FILE_ERROR = "File Error";
    private static final String MEMORY_LIMIT_EXCEEDED = "Memory Limit Exceeded";
    private static final String OUTPUT_LIMIT_EXCEEDED = "Output Limit Exceeded";
    private static final String TIME_LIMIT_EXCEEDED = "Time Limit Exceeded";
    private static final String COLLECT_SIZE_EXCEEDED = "CollectSizeExceeded";
    /** {@code File.java:12: error: ...} — the only javac output line that is a reason, not source. */
    private static final java.util.regex.Pattern DIAGNOSTIC_LINE =
            java.util.regex.Pattern.compile("^\\S+:\\d+: (error|warning|note):");
    private static final int MAX_DIAGNOSTIC_LINES = 3;

    /** The compile stage: one compile per round, shared by every test point. */
    public CompileResult classifyCompile(RunResult result, JudgeEnvironment environment) {
        if (result == null) {
            return CompileResult.platformFailure(ExecutionOutcome.PLATFORM_ERROR,
                    "the sandbox returned no compile result");
        }
        CompileEvidence evidence = evidenceOf(result, diagnosticOf(result, environment));
        if (INTERNAL_ERROR.equals(result.status())) {
            // The pinned image reports a missing compiler as Internal Error with an execve message.
            String marker = mentionsMissingExecutable(result.error())
                    ? ExecutionOutcome.ENVIRONMENT_MISSING : ExecutionOutcome.PLATFORM_ERROR;
            return new CompileResult(false, marker + ": " + describe(result),
                    evidence);
        }
        if (FILE_ERROR.equals(result.status())) {
            return new CompileResult(false, ExecutionOutcome.ENVIRONMENT_MISSING + ": " + describe(result),
                    evidence);
        }
        if (ACCEPTED.equals(result.status()) && cachedClassFile(result, environment) != null) {
            return new CompileResult(true, null, evidence);
        }
        // BR-04: a compile-stage resource limit is a compile error, not a platform error.
        String detail = evidence.diagnostic() == null || evidence.diagnostic().isBlank()
                ? describe(result) : evidence.diagnostic();
        return new CompileResult(false,
                ExecutionOutcome.COMPILE_ERROR + ": " + EvidenceText.reason(detail), evidence);
    }

    /** The class file id the sandbox cached for the compile result, or {@code null}. */
    public String cachedClassFile(RunResult result, JudgeEnvironment environment) {
        if (result == null || result.fileIds() == null) {
            return null;
        }
        String fileId = result.fileIds().get(environment.classFileName());
        return fileId == null || fileId.isBlank() ? null : fileId;
    }

    /**
     * Classifies a user RUN: the same platform/resource checks as a validation point, but with no
     * expected output, so normal completion is AC ("run completed") rather than a BR-03 comparison.
     */
    public PointResult classifyUserRun(RunResult result, ResourceLimits limits) {
        if (result == null) {
            return PointResult.of(ExecutionVerdict.SE, null, "the sandbox returned no run result");
        }
        String summary = summaryOf(result);
        if (INTERNAL_ERROR.equals(result.status())) {
            return PointResult.of(ExecutionVerdict.SE, summary, "sandbox internal error");
        }
        if (FILE_ERROR.equals(result.status()) || mentionsMissingExecutable(result.error())) {
            return PointResult.of(ExecutionVerdict.SE, summary, "environment missing");
        }
        if (memoryExceeded(result, limits)) {
            return PointResult.of(ExecutionVerdict.MLE, summary, "peak memory exceeded the limit");
        }
        if (outputExceeded(result)) {
            return PointResult.of(ExecutionVerdict.OLE, summary, "output limit exceeded");
        }
        if (timeExceeded(result, limits)) {
            return PointResult.of(ExecutionVerdict.TLE, summary, "time limit exceeded");
        }
        if (abnormalExit(result)) {
            return PointResult.of(ExecutionVerdict.RE, summary, describe(result));
        }
        return PointResult.of(ExecutionVerdict.AC, summary, null);
    }

    /** One test point: the verdict plus the evidence that produced it. */
    public PointResult classifyRun(RunResult result, ResourceLimits limits, byte[] stdout,
                                   byte[] expectedOutput) {
        if (result == null) {
            return PointResult.of(ExecutionVerdict.SE, null, "the sandbox returned no run result");
        }
        String summary = summaryOf(result);
        if (INTERNAL_ERROR.equals(result.status())) {
            return PointResult.of(ExecutionVerdict.SE, summary, "sandbox internal error: "
                    + EvidenceText.reason(describe(result)));
        }
        if (FILE_ERROR.equals(result.status()) || mentionsMissingExecutable(result.error())) {
            return PointResult.of(ExecutionVerdict.SE, summary,
                    "environment missing: " + EvidenceText.reason(describe(result)));
        }
        if (memoryExceeded(result, limits)) {
            return PointResult.of(ExecutionVerdict.MLE, summary,
                    "peak memory " + mebibytes(result.memory()) + " MiB exceeded the limit of "
                            + limits.memoryMiB() + " MiB");
        }
        if (outputExceeded(result)) {
            String recovered = OUTPUT_LIMIT_EXCEEDED.equals(result.status()) ? ""
                    : " (recovered over raw " + result.status() + ")";
            return PointResult.of(ExecutionVerdict.OLE, summary,
                    COLLECT_SIZE_EXCEEDED + recovered);
        }
        if (timeExceeded(result, limits)) {
            String kind = result.time() != null && result.time() > limits.cpuLimitNanos()
                    ? "CPU" : "wall clock";
            return PointResult.of(ExecutionVerdict.TLE, summary,
                    kind + " limit exceeded (" + describe(result) + ")");
        }
        if (abnormalExit(result)) {
            return PointResult.of(ExecutionVerdict.RE, summary, describe(result));
        }
        if (!Br03TokenComparator.matches(stdout, expectedOutput)) {
            return PointResult.of(ExecutionVerdict.WA, summary, "BR-03 token mismatch");
        }
        return PointResult.of(ExecutionVerdict.AC, summary, null);
    }

    private boolean memoryExceeded(RunResult result, ResourceLimits limits) {
        return MEMORY_LIMIT_EXCEEDED.equals(result.status())
                || (result.memory() != null && result.memory() > limits.memoryLimitBytes());
    }

    private boolean outputExceeded(RunResult result) {
        if (OUTPUT_LIMIT_EXCEEDED.equals(result.status())) {
            return true;
        }
        List<FileError> errors = result.fileError();
        return errors != null && errors.stream()
                .anyMatch(error -> error != null && COLLECT_SIZE_EXCEEDED.equals(error.type()));
    }

    private boolean timeExceeded(RunResult result, ResourceLimits limits) {
        return TIME_LIMIT_EXCEEDED.equals(result.status())
                || (result.time() != null && result.time() > limits.cpuLimitNanos())
                || (result.runTime() != null && result.runTime() > limits.clockLimitNanos());
    }

    private boolean abnormalExit(RunResult result) {
        return !ACCEPTED.equals(result.status())
                || result.exitStatus() == null
                || result.exitStatus() != 0
                || (result.procPeak() != null && result.procPeak() >= PROC_LIMIT);
    }

    private static boolean mentionsMissingExecutable(String error) {
        if (error == null) {
            return false;
        }
        String lower = error.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("execve") || lower.contains("no such file");
    }

    private static String describe(RunResult result) {
        StringBuilder description = new StringBuilder(String.valueOf(result.status()));
        if (result.exitStatus() != null) {
            description.append(" exit=").append(result.exitStatus());
        }
        if (result.procPeak() != null) {
            description.append(" proc=").append(result.procPeak());
        }
        if (result.error() != null && !result.error().isBlank()) {
            description.append(' ').append(EvidenceText.oneLine(result.error()));
        }
        return EvidenceText.oneLine(description.toString());
    }

    private static String summaryOf(RunResult result) {
        return EvidenceText.summary("cpu=" + milliseconds(result.time()) + "ms wall="
                + milliseconds(result.runTime()) + "ms mem=" + mebibytes(result.memory())
                + "MiB proc=" + (result.procPeak() == null ? "-" : result.procPeak()));
    }

    private static CompileEvidence evidenceOf(RunResult result, String diagnostic) {
        return new CompileEvidence(result.status(), result.exitStatus(),
                result.time() == null ? null : result.time() / 1_000_000L,
                result.runTime() == null ? null : result.runTime() / 1_000_000L,
                result.memory(), diagnostic);
    }

    /**
     * A bounded compile diagnostic. javac echoes the offending source line and a caret line around
     * every message, so only the {@code file:line: error: message} lines are kept: the reason for a
     * CE is published, the program body never is.
     */
    private static String diagnosticOf(RunResult result, JudgeEnvironment environment) {
        String raw = firstNonBlank(fileContent(result, "stderr"), fileContent(result, "stdout"),
                result.error());
        if (raw == null) {
            return null;
        }
        java.util.List<String> kept = new java.util.ArrayList<>();
        for (String line : raw.split("\\R")) {
            String trimmed = line.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (DIAGNOSTIC_LINE.matcher(trimmed).find()) {
                kept.add(trimmed);
                if (kept.size() == MAX_DIAGNOSTIC_LINES) {
                    break;
                }
            }
        }
        String chosen = kept.isEmpty() ? EvidenceText.oneLine(raw) : String.join(" | ", kept);
        String sanitised = chosen
                .replace(environment.javacPath(), "javac")
                .replace(environment.sourceFileName(), "source");
        return EvidenceText.summary(sanitised);
    }

    private static String fileContent(RunResult result, String name) {
        if (result.files() == null) {
            return null;
        }
        return result.files().get(name);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    /** A measurement the sandbox did not report stays unknown and is never printed as zero. */
    private static String milliseconds(Long nanos) {
        return nanos == null ? "-" : String.valueOf(nanos / 1_000_000L);
    }

    private static String mebibytes(Long bytes) {
        if (bytes == null) {
            return "-";
        }
        return String.format(java.util.Locale.ROOT, "%.1f", bytes / (1024.0 * 1024.0));
    }

    /** Outcome of the compile stage: either a cached class file or a round-level failure marker. */
    public record CompileResult(boolean compiled, String failureReason, CompileEvidence evidence) {

        static CompileResult platformFailure(String marker, String detail) {
            return new CompileResult(false, marker + ": " + detail, null);
        }
    }

    /** Outcome of one test point. */
    public record PointResult(ExecutionVerdict verdict, String evidenceSummary, String failureReason) {

        static PointResult of(ExecutionVerdict verdict, String evidenceSummary, String failureReason) {
            return new PointResult(verdict, EvidenceText.summary(evidenceSummary),
                    failureReason == null ? null : EvidenceText.reason(failureReason));
        }
    }
}
