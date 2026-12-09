package com.jack.bytejudge.judge.execution.application;

import com.jack.bytejudge.judge.execution.domain.CompileEvidence;
import com.jack.bytejudge.judge.execution.domain.ExecutionCaseVerdict;
import com.jack.bytejudge.judge.execution.domain.ExecutionOutcome;
import com.jack.bytejudge.judge.execution.domain.ExecutionPoint;
import com.jack.bytejudge.judge.execution.domain.ExecutionRequest;
import com.jack.bytejudge.judge.execution.domain.ExecutionVerdict;
import com.jack.bytejudge.judge.execution.domain.JudgeEnvironment;
import com.jack.bytejudge.judge.execution.domain.ResourceLimits;
import com.jack.bytejudge.judge.execution.domain.VerdictClassifier;
import com.jack.bytejudge.judge.sandbox.GoJudgeClient;
import com.jack.bytejudge.judge.sandbox.protocol.Cmd;
import com.jack.bytejudge.judge.sandbox.protocol.CmdFile;
import com.jack.bytejudge.judge.sandbox.protocol.RunResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Runs one validation execution: compile once on the compile pool, then run each test point serially
 * on the run pool and classify it against BR-03/BR-04.
 *
 * <p>The two pools are separate {@link GoJudgeClient} instances because BR-05 requires different
 * writable quotas for compilation (256 MiB / 4096 files) and for a single test point (64 MiB / 1024
 * files), and one go-judge instance serves only one mount configuration.
 *
 * <p>Sandbox transport failures are not turned into verdicts: they surface as
 * {@link com.jack.bytejudge.judge.sandbox.SandboxException} and are answered with 503, because a
 * sandbox that did not answer tells us nothing about the program. A sandbox that did answer is
 * classified, including its {@code Internal Error} answers, which are SE.
 */
public final class ValidationExecutionService {

    /** BR-05 compile budget: wall clock 30 s, memory 1024 MiB, 128 processes, 1 MiB per stream. */
    static final long COMPILE_CPU_NANOS = TimeUnit.SECONDS.toNanos(30);
    static final long COMPILE_CLOCK_NANOS = TimeUnit.SECONDS.toNanos(30);
    static final long COMPILE_MEMORY_BYTES = 1024L * 1024L * 1024L;

    private static final Logger LOG = LoggerFactory.getLogger(ValidationExecutionService.class);
    private static final String STDOUT = "stdout";
    private static final String STDERR = "stderr";
    private static final String DEV_NULL = "/dev/null";

    private final GoJudgeClient compileSandbox;
    private final GoJudgeClient runSandbox;
    private final ExecutionEnvironmentRegistry environments;
    private final VerdictClassifier classifier;

    public ValidationExecutionService(GoJudgeClient compileSandbox, GoJudgeClient runSandbox,
                                      ExecutionEnvironmentRegistry environments,
                                      VerdictClassifier classifier) {
        this.compileSandbox = compileSandbox;
        this.runSandbox = runSandbox;
        this.environments = environments;
        this.classifier = classifier;
    }

    public ExecutionOutcome execute(ExecutionRequest request) {
        JudgeEnvironment environment = environments.require(request.environmentId());
        String classFileId = null;
        try {
            RunResult compileResult = compileOnce(request, environment);
            VerdictClassifier.CompileResult compile = classifier.classifyCompile(compileResult, environment);
            if (!compile.compiled()) {
                LOG.warn("validation round {} failed to compile: {}", request.roundId(),
                        compile.failureReason());
                return ExecutionOutcome.failed(compile.failureReason(), compile.evidence());
            }
            classFileId = classifier.cachedClassFile(compileResult, environment);
            return runPoints(request, environment, classFileId, compile.evidence());
        } finally {
            // A cached class file is released even when a later point failed; the sandbox owns it.
            releaseQuietly(classFileId);
        }
    }

    private RunResult compileOnce(ExecutionRequest request, JudgeEnvironment environment) {
        Cmd command = new Cmd(
                environment.compileArgs(),
                List.of(environment.sandboxPath()),
                List.of(new CmdFile(DEV_NULL, null, null, null, null),
                        new CmdFile(null, null, STDOUT, VerdictClassifier.OUTPUT_LIMIT_BYTES, null),
                        new CmdFile(null, null, STDERR, VerdictClassifier.OUTPUT_LIMIT_BYTES, null)),
                COMPILE_CPU_NANOS,
                COMPILE_MEMORY_BYTES,
                COMPILE_CLOCK_NANOS,
                VerdictClassifier.PROC_LIMIT,
                Map.of(environment.sourceFileName(),
                        new CmdFile(null, request.program().utf8Source(), null, null, null)),
                List.of(environment.classFileName()));
        return compileSandbox.run(List.of(command)).get(0);
    }

    private ExecutionOutcome runPoints(ExecutionRequest request, JudgeEnvironment environment,
                                       String classFileId, CompileEvidence compileEvidence) {
        ResourceLimits limits = request.limits();
        List<ExecutionCaseVerdict> verdicts = new ArrayList<>();
        for (ExecutionPoint point : request.points()) {
            PointRun run = runPoint(environment, limits, classFileId, point);
            VerdictClassifier.PointResult result = classifier.classifyRun(run.result(), limits,
                    run.stdout(), point.expectedOutput());
            verdicts.add(new ExecutionCaseVerdict(point.inputCaseNo(), result.verdict(),
                    result.evidenceSummary(), result.failureReason()));
            verdicts.add(new ExecutionCaseVerdict(point.expectedOutputCaseNo(), result.verdict(),
                    result.evidenceSummary(), result.failureReason()));
            if (result.verdict() != ExecutionVerdict.AC) {
                // BR-04: the first non-AC point ends the run; later points are not executed.
                LOG.info("validation round {} stopped at point {}: {}", request.roundId(),
                        point.pointNo(), result.verdict());
                break;
            }
        }
        boolean allAc = verdicts.size() == request.points().size() * 2
                && verdicts.stream().allMatch(verdict -> verdict.verdict() == ExecutionVerdict.AC);
        return new ExecutionOutcome(allAc ? ExecutionOutcome.PASSED : ExecutionOutcome.FAILED, null,
                compileEvidence, verdicts);
    }

    private PointRun runPoint(JudgeEnvironment environment, ResourceLimits limits, String classFileId,
                              ExecutionPoint point) {
        String stdin = new String(point.input(), StandardCharsets.UTF_8);
        Cmd command = new Cmd(
                environment.runArgs(limits),
                List.of(environment.sandboxPath()),
                List.of(new CmdFile(null, stdin, null, null, null),
                        new CmdFile(null, null, STDOUT, VerdictClassifier.OUTPUT_LIMIT_BYTES, null),
                        new CmdFile(null, null, STDERR, VerdictClassifier.OUTPUT_LIMIT_BYTES, null)),
                limits.cpuLimitNanos(),
                limits.memoryLimitBytes(),
                limits.clockLimitNanos(),
                VerdictClassifier.PROC_LIMIT,
                Map.of(environment.classFileName(), new CmdFile(null, null, null, null, classFileId)),
                List.of(STDOUT, STDERR));
        RunResult result = runSandbox.run(List.of(command)).get(0);
        try {
            return new PointRun(result, readStdout(result));
        } finally {
            releaseQuietly(cachedFile(result, STDOUT));
            releaseQuietly(cachedFile(result, STDERR));
        }
    }

    /**
     * The exact stdout bytes, which is what BR-03 compares. A point that produced no output reports
     * no cached stdout at all; that is empty output, not an unknown measurement. A sandbox that
     * refuses the read is a transport failure and is not silently read as empty.
     */
    private byte[] readStdout(RunResult result) {
        String fileId = cachedFile(result, STDOUT);
        return fileId == null ? new byte[0] : runSandbox.fetchFile(fileId);
    }

    private static String cachedFile(RunResult result, String name) {
        if (result.fileIds() == null) {
            return null;
        }
        String fileId = result.fileIds().get(name);
        return fileId == null || fileId.isBlank() ? null : fileId;
    }

    /** Cleanup must not turn a completed execution into a failure; the sandbox log keeps the trace. */
    private void releaseQuietly(String fileId) {
        if (fileId == null) {
            return;
        }
        try {
            runSandbox.deleteFile(fileId);
        } catch (RuntimeException ignored) {
            LOG.debug("a cached sandbox file could not be released", ignored);
        }
    }

    private record PointRun(RunResult result, byte[] stdout) {
    }
}
