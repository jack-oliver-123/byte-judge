package com.jack.bytejudge.judge.execution.domain;

import com.jack.bytejudge.judge.sandbox.protocol.FileError;
import com.jack.bytejudge.judge.sandbox.protocol.RunResult;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BR-04 evidence priority. The interesting cases are the ones where go-judge's own status disagrees
 * with the required verdict: an output overrun that also hits the wall clock is reported as
 * {@code Time Limit Exceeded} but must be OLE, and a process-limit hit is reported as a wall-clock
 * TLE but must not silently become a pass.
 */
class VerdictClassifierTest {

    private static final ResourceLimits LIMITS = new ResourceLimits(2_000, 5_000, 512);
    private static final JudgeEnvironment ENVIRONMENT = new JudgeEnvironment("java21-test",
            "/usr/lib/jvm/bin/javac", "/usr/lib/jvm/bin/java", "Main.java", "Main",
            List.of("-XX:+UseSerialGC"), 75);

    private final VerdictClassifier classifier = new VerdictClassifier();

    @Test
    void aMatchingNormalExitIsAccepted() {
        var result = classifier.classifyRun(run("Accepted", 0, 92_000_000L, 361_000_000L, 50_331_648L, 13L),
                LIMITS, utf8("3\n"), utf8("  3\t"));

        assertThat(result.verdict()).isEqualTo(ExecutionVerdict.AC);
        assertThat(result.failureReason()).isNull();
        assertThat(result.evidenceSummary()).contains("cpu=92ms").contains("wall=361ms");
    }

    @Test
    void aMismatchedOutputIsWrongAnswer() {
        var result = classifier.classifyRun(run("Accepted", 0, 1L, 2L, 3L, 4L), LIMITS,
                utf8("4\n"), utf8("3\n"));

        assertThat(result.verdict()).isEqualTo(ExecutionVerdict.WA);
        assertThat(result.failureReason()).isEqualTo("BR-03 token mismatch");
    }

    @Test
    void outputLimitRecoveredFromAWallClockTimeoutStaysOle() {
        // The prototype recorded exactly this shape for ole-under-tle: raw status TLE, fileError
        // carries CollectSizeExceeded, and BR-04 requires OLE because OLE outranks TLE.
        RunResult raw = new RunResult("Time Limit Exceeded", 9, 116_000_000L, 5_018_000_000L,
                51_494_912L, 13L, Map.of(), Map.of(),
                null, List.of(new FileError("stdout", "CollectSizeExceeded", "size exceeded")));

        var result = classifier.classifyRun(raw, LIMITS, utf8("..."), utf8(""));

        assertThat(result.verdict()).isEqualTo(ExecutionVerdict.OLE);
        assertThat(result.failureReason()).contains("CollectSizeExceeded")
                .contains("recovered over raw Time Limit Exceeded");
    }

    @Test
    void memoryLimitOutranksEveryOtherEvidence() {
        // Peak memory is reported 16 KiB above the requested limit because the cgroup ceiling is
        // memoryLimit + ExtraMemoryLimit; that still means the limit was hit.
        RunResult raw = run("Memory Limit Exceeded", 9, 925_000_000L, 1_086_000_000L,
                512L * 1024 * 1024 + 16 * 1024, 13L);
        RunResult overOutput = new RunResult("Output Limit Exceeded", 9, 925_000_000L,
                1_086_000_000L, 512L * 1024 * 1024 + 16 * 1024, 13L, Map.of(), Map.of(),
                null, List.of(new FileError("stdout", "CollectSizeExceeded", "size exceeded")));

        assertThat(classifier.classifyRun(raw, LIMITS, utf8(""), utf8("")).verdict())
                .isEqualTo(ExecutionVerdict.MLE);
        assertThat(classifier.classifyRun(overOutput, LIMITS, utf8(""), utf8("")).verdict())
                .isEqualTo(ExecutionVerdict.MLE);
    }

    @Test
    void timeoutsAreClassifiedByWhichLimitWasHit() {
        var cpu = classifier.classifyRun(run("Time Limit Exceeded", 9, 2_106_000_000L,
                2_832_000_000L, 50_000_000L, 13L), LIMITS, utf8(""), utf8(""));
        var wall = classifier.classifyRun(run("Time Limit Exceeded", 9, 225_000_000L,
                5_016_000_000L, 49_000_000L, 13L), LIMITS, utf8(""), utf8(""));

        assertThat(cpu.verdict()).isEqualTo(ExecutionVerdict.TLE);
        assertThat(cpu.failureReason()).contains("CPU");
        assertThat(wall.verdict()).isEqualTo(ExecutionVerdict.TLE);
        assertThat(wall.failureReason()).contains("wall clock");
    }

    @Test
    void aNonZeroExitWithoutLimitEvidenceIsRuntimeError() {
        var result = classifier.classifyRun(run("Nonzero Exit Status", 1, 118_000_000L,
                460_000_000L, 49_600_000L, 13L), LIMITS, utf8(""), utf8(""));

        assertThat(result.verdict()).isEqualTo(ExecutionVerdict.RE);
        assertThat(result.failureReason()).contains("exit=1");
    }

    @Test
    void hittingTheProcessLimitIsARuntimeErrorNotAPass() {
        var result = classifier.classifyRun(run("Accepted", 0, 100_000_000L, 200_000_000L,
                50_000_000L, VerdictClassifier.PROC_LIMIT), LIMITS, utf8("3\n"), utf8("3\n"));

        assertThat(result.verdict()).isEqualTo(ExecutionVerdict.RE);
        assertThat(result.evidenceSummary()).contains("proc=128");
    }

    @Test
    void aSandboxInternalErrorIsAPlatformErrorAndNeverACompileError() {
        RunResult raw = new RunResult("Internal Error", 0, 1_000_000L, 0L, 300_000L, 1L,
                Map.of(), Map.of(), "execve: no such file or directory", null);

        assertThat(classifier.classifyRun(raw, LIMITS, utf8(""), utf8("")).verdict())
                .isEqualTo(ExecutionVerdict.SE);
        assertThat(classifier.classifyCompile(raw, ENVIRONMENT).failureReason())
                .startsWith(ExecutionOutcome.ENVIRONMENT_MISSING);
    }

    @Test
    void aSuccessfulCompileReturnsTheCachedClassFile() {
        RunResult raw = new RunResult("Accepted", 0, 4_483_000_000L, 3_162_000_000L, 87_162_880L, 29L,
                Map.of("stderr", ""), Map.of("Main.class", "class-fid"), null, null);

        var compile = classifier.classifyCompile(raw, ENVIRONMENT);

        assertThat(compile.compiled()).isTrue();
        assertThat(compile.failureReason()).isNull();
        assertThat(classifier.cachedClassFile(raw, ENVIRONMENT)).isEqualTo("class-fid");
        assertThat(compile.evidence().cpuMs()).isEqualTo(4_483L);
    }

    @Test
    void aCompileErrorCarriesABoundedDiagnostic() {
        RunResult raw = new RunResult("Nonzero Exit Status", 1, 4_483_000_000L, 3_162_000_000L,
                87_162_880L, 29L, Map.of("stderr", "Main.java:4: error: ';' expected\n    int x = 1\n"),
                Map.of(), null, null);

        var compile = classifier.classifyCompile(raw, ENVIRONMENT);

        assertThat(compile.compiled()).isFalse();
        assertThat(compile.failureReason()).startsWith(ExecutionOutcome.COMPILE_ERROR);
        assertThat(compile.evidence().diagnostic()).contains("error: ';' expected");
    }

    @Test
    void aCompileDiagnosticNeverEchoesTheProgramBody() {
        RunResult raw = new RunResult("Nonzero Exit Status", 1, 1_013_000_000L, 1_000_000_000L,
                88_354_816L, 29L, Map.of("stderr", """
                        Main.java:1: error: illegal start of expression
                        public class Main { int x = ; }
                        ^
                        1 error
                        """), Map.of(), null, null);

        var compile = classifier.classifyCompile(raw, ENVIRONMENT);

        assertThat(compile.evidence().diagnostic())
                .contains("error: illegal start of expression")
                .doesNotContain("public class Main")
                .doesNotContain("1 error");
        assertThat(compile.failureReason()).doesNotContain("public class Main");
    }

    @Test
    void aCompileStageResourceLimitIsCompileErrorNotPlatformError() {
        RunResult raw = new RunResult("Time Limit Exceeded", 9, 30_000_000_000L, 30_000_000_000L,
                200_000_000L, 29L, Map.of(), Map.of(), null, null);

        assertThat(classifier.classifyCompile(raw, ENVIRONMENT).failureReason())
                .startsWith(ExecutionOutcome.COMPILE_ERROR);
    }

    @Test
    void anAcceptedCompileWithoutTheClassFileIsCompileError() {
        RunResult raw = new RunResult("Accepted", 0, 1L, 2L, 3L, 4L, Map.of(), Map.of(), null, null);

        assertThat(classifier.classifyCompile(raw, ENVIRONMENT).compiled()).isFalse();
        assertThat(classifier.classifyCompile(raw, ENVIRONMENT).failureReason())
                .startsWith(ExecutionOutcome.COMPILE_ERROR);
    }

    @Test
    void unknownMeasurementsAreReportedAsUnknownInsteadOfZero() {
        var result = classifier.classifyRun(run("Accepted", 0, null, null, null, null), LIMITS,
                utf8(""), utf8(""));

        assertThat(result.verdict()).isEqualTo(ExecutionVerdict.AC);
        assertThat(result.evidenceSummary()).isEqualTo("cpu=-ms wall=-ms mem=-MiB proc=-");
    }

    private static RunResult run(String status, Integer exitStatus, Long time, Long runTime,
                                 Long memory, Long procPeak) {
        return new RunResult(status, exitStatus, time, runTime, memory, procPeak, Map.of(), Map.of(),
                null, null);
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
