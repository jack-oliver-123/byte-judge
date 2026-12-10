package com.jack.bytejudge.judge.userrun.application;

import com.jack.bytejudge.judge.execution.application.ExecutionEnvironmentRegistry;
import com.jack.bytejudge.judge.execution.domain.ExecutionVerdict;
import com.jack.bytejudge.judge.execution.domain.JudgeEnvironment;
import com.jack.bytejudge.judge.execution.domain.ResourceLimits;
import com.jack.bytejudge.judge.execution.domain.VerdictClassifier;
import com.jack.bytejudge.judge.sandbox.GoJudgeClient;
import com.jack.bytejudge.judge.sandbox.SandboxException;
import com.jack.bytejudge.judge.sandbox.protocol.Cmd;
import com.jack.bytejudge.judge.sandbox.protocol.CmdFile;
import com.jack.bytejudge.judge.sandbox.protocol.RunResult;
import com.jack.bytejudge.judge.userrun.domain.InvalidUserRunRequestException;
import com.jack.bytejudge.judge.userrun.domain.UserRunOutcome;
import com.jack.bytejudge.judge.userrun.domain.UserRunRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Executes one user RUN on the same restricted sandbox as validation but with the user's own input
 * as the only test point. There is no expected output, so no AC/WA verdict exists here: a completed
 * run is RUN_COMPLETED, and resource/platform failures are classified by the same BR-04 rules.
 *
 * <p>stdout/stderr are fetched from the sandbox cache and bounded to the C-side 16 KiB display
 * limit before leaving the judge; the sandbox itself still enforces the real BR-05 output cap.
 */
public final class UserRunExecutionService {
    static final long COMPILE_CPU_NANOS = TimeUnit.SECONDS.toNanos(30);
    static final long COMPILE_CLOCK_NANOS = TimeUnit.SECONDS.toNanos(30);
    static final long COMPILE_MEMORY_BYTES = 1024L * 1024L * 1024L;
    public static final int DISPLAY_LIMIT_BYTES = 16 * 1024;

    private static final Logger LOG = LoggerFactory.getLogger(UserRunExecutionService.class);
    private static final String STDOUT = "stdout";
    private static final String STDERR = "stderr";
    private static final String DEV_NULL = "/dev/null";

    private final GoJudgeClient compileSandbox;
    private final GoJudgeClient runSandbox;
    private final ExecutionEnvironmentRegistry environments;
    private final VerdictClassifier classifier;

    public UserRunExecutionService(GoJudgeClient compileSandbox, GoJudgeClient runSandbox,
                                   ExecutionEnvironmentRegistry environments,
                                   VerdictClassifier classifier) {
        this.compileSandbox = compileSandbox;
        this.runSandbox = runSandbox;
        this.environments = environments;
        this.classifier = classifier;
    }

    public UserRunOutcome execute(UserRunRequest request) {
        JudgeEnvironment environment = environments.require(request.environmentId());
        String classFileId = null;
        try {
            RunResult compiled = compileSandbox.run(List.of(new Cmd(
                    environment.compileArgs(),
                    List.of(environment.sandboxPath()),
                    List.of(new CmdFile(DEV_NULL, null, null, null, null),
                            new CmdFile(null, null, STDOUT, VerdictClassifier.OUTPUT_LIMIT_BYTES, null),
                            new CmdFile(null, null, STDERR, VerdictClassifier.OUTPUT_LIMIT_BYTES, null)),
                    COMPILE_CPU_NANOS, COMPILE_MEMORY_BYTES, COMPILE_CLOCK_NANOS,
                    VerdictClassifier.PROC_LIMIT,
                    Map.of(environment.sourceFileName(),
                            new CmdFile(null, new String(request.source(), StandardCharsets.UTF_8),
                                    null, null, null)),
                    List.of(environment.classFileName())))).get(0);
            var compile = classifier.classifyCompile(compiled, environment);
            if (!compile.compiled()) {
                String diagnostic = compile.evidence() == null ? "" : compile.evidence().diagnostic();
                String reason = compile.failureReason() == null ? "" : compile.failureReason();
                String message = diagnostic == null || diagnostic.isBlank() ? reason : diagnostic;
                return new UserRunOutcome(UserRunOutcome.COMPILE_ERROR, "", message == null ? "" : message,
                        false, false);
            }
            classFileId = classifier.cachedClassFile(compiled, environment);

            ResourceLimits limits = request.limits();
            RunResult result = runSandbox.run(List.of(new Cmd(
                    environment.runArgs(limits),
                    List.of(environment.sandboxPath()),
                    List.of(new CmdFile(null, new String(request.input(), StandardCharsets.UTF_8),
                                    null, null, null),
                            new CmdFile(null, null, STDOUT, VerdictClassifier.OUTPUT_LIMIT_BYTES, null),
                            new CmdFile(null, null, STDERR, VerdictClassifier.OUTPUT_LIMIT_BYTES, null)),
                    limits.cpuLimitNanos(), limits.memoryLimitBytes(), limits.clockLimitNanos(),
                    VerdictClassifier.PROC_LIMIT,
                    Map.of(environment.classFileName(), new CmdFile(null, null, null, null, classFileId)),
                    List.of(STDOUT, STDERR)))).get(0);

            String stdoutId = cachedFile(result, STDOUT);
            String stderrId = cachedFile(result, STDERR);
            byte[] stdoutBytes = stdoutId == null ? new byte[0] : runSandbox.fetchFile(stdoutId);
            byte[] stderrBytes = stderrId == null ? new byte[0] : runSandbox.fetchFile(stderrId);
            try {
                String status = statusOf(classifier.classifyUserRun(result, limits).verdict());
                return display(status, stdoutBytes, stderrBytes);
            } finally {
                releaseQuietly(stdoutId);
                releaseQuietly(stderrId);
            }
        } finally {
            releaseQuietly(classFileId);
        }
    }

    /** No expected output exists, so the classifier's WA branch cannot be reached here. */
    private static String statusOf(ExecutionVerdict verdict) {
        return switch (verdict) {
            case AC -> UserRunOutcome.RUN_COMPLETED;
            case CE -> UserRunOutcome.COMPILE_ERROR;
            case SE -> UserRunOutcome.SYSTEM_ERROR;
            case TLE, MLE, OLE -> UserRunOutcome.RESOURCE_LIMIT;
            case RE, WA -> UserRunOutcome.RUNTIME_ERROR;
        };
    }

    private static UserRunOutcome display(String status, byte[] stdout, byte[] stderr) {
        DisplayText out = displayText(stdout);
        DisplayText err = displayText(stderr);
        return new UserRunOutcome(status, out.text(), err.text(), out.truncated(), err.truncated());
    }

    /** Cuts on a UTF-8 code-point boundary, never in the middle of a multi-byte character. */
    private static DisplayText displayText(byte[] bytes) {
        if (bytes.length <= DISPLAY_LIMIT_BYTES) {
            return new DisplayText(new String(bytes, StandardCharsets.UTF_8), false);
        }
        int end = DISPLAY_LIMIT_BYTES;
        while (end > 0 && (bytes[end] & 0xC0) == 0x80) {
            end--;
        }
        return new DisplayText(new String(bytes, 0, end, StandardCharsets.UTF_8), true);
    }

    private record DisplayText(String text, boolean truncated) { }

    private static String cachedFile(RunResult result, String name) {
        if (result.fileIds() == null) {
            return null;
        }
        String id = result.fileIds().get(name);
        return id == null || id.isBlank() ? null : id;
    }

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
}
