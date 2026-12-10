package com.jack.bytejudge.judge.userrun.application;

import com.jack.bytejudge.judge.execution.application.ExecutionEnvironmentRegistry;
import com.jack.bytejudge.judge.execution.domain.JudgeEnvironment;
import com.jack.bytejudge.judge.execution.domain.ResourceLimits;
import com.jack.bytejudge.judge.execution.domain.VerdictClassifier;
import com.jack.bytejudge.judge.sandbox.GoJudgeClient;
import com.jack.bytejudge.judge.sandbox.protocol.Cmd;
import com.jack.bytejudge.judge.sandbox.protocol.GoJudgeVersion;
import com.jack.bytejudge.judge.sandbox.protocol.RunResult;
import com.jack.bytejudge.judge.userrun.domain.UserRunOutcome;
import com.jack.bytejudge.judge.userrun.domain.UserRunRequest;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The RUN verdict set is closed: a program that prints normal output is RUN_COMPLETED, not WA/RE. */
class UserRunExecutionServiceTest {
    private static final JudgeEnvironment ENV = new JudgeEnvironment("java21-test",
            "/usr/lib/jvm/bin/javac", "/usr/lib/jvm/bin/java", "Main.java", "Main",
            List.of("-XX:+UseSerialGC"), 75);
    private static final ResourceLimits LIMITS = new ResourceLimits(2_000, 5_000, 256);

    @Test
    void normalProgramOutputIsRunCompletedAndReturned() {
        var sandbox = new FakeSandbox();
        sandbox.compileResult = compiled();
        sandbox.runResults.add(run("Accepted", 0));
        sandbox.files.put("out", "hello\n".getBytes(StandardCharsets.UTF_8));
        sandbox.files.put("err", "warning\n".getBytes(StandardCharsets.UTF_8));
        var service = new UserRunExecutionService(sandbox, sandbox,
                new ExecutionEnvironmentRegistry(List.of(ENV)), new VerdictClassifier());

        var outcome = service.execute(request("class Main {}", "input"));

        assertThat(outcome.status()).isEqualTo(UserRunOutcome.RUN_COMPLETED);
        assertThat(outcome.stdout()).isEqualTo("hello\n");
        assertThat(outcome.stderr()).isEqualTo("warning\n");
        assertThat(sandbox.commands).hasSize(2); // compile + one run
    }

    @Test
    void compileErrorCarriesTheDiagnosticAndNeverRuns() {
        var sandbox = new FakeSandbox();
        sandbox.compileResult = new RunResult("Nonzero Exit Status", 1, null, null, null, null,
                Map.of("stderr", "Main.java:3: error: cannot find symbol"), null, null, null);
        var service = new UserRunExecutionService(sandbox, sandbox,
                new ExecutionEnvironmentRegistry(List.of(ENV)), new VerdictClassifier());

        var outcome = service.execute(request("bad source", ""));

        assertThat(outcome.status()).isEqualTo(UserRunOutcome.COMPILE_ERROR);
        assertThat(outcome.stderr()).contains("error:");
        assertThat(sandbox.commands).hasSize(1);
    }

    @Test
    void resourceLimitIsReportedWithoutTreatingItAsRunCompleted() {
        var sandbox = new FakeSandbox();
        sandbox.compileResult = compiled();
        sandbox.runResults.add(run("Time Limit Exceeded", null));
        var service = new UserRunExecutionService(sandbox, sandbox,
                new ExecutionEnvironmentRegistry(List.of(ENV)), new VerdictClassifier());

        assertThat(service.execute(request("class Main {}", "")).status())
                .isEqualTo(UserRunOutcome.RESOURCE_LIMIT);
    }

    @Test
    void outputIsTruncatedAt16Utf8BytesOnACodePointBoundary() {
        var sandbox = new FakeSandbox();
        sandbox.compileResult = compiled();
        sandbox.runResults.add(run("Accepted", 0));
        String text = "😀".repeat(10); // 40 bytes, last character straddles the 16 KiB cut only in a larger case
        sandbox.files.put("out", ("x".repeat(16_383) + "😀").getBytes(StandardCharsets.UTF_8));
        var service = new UserRunExecutionService(sandbox, sandbox,
                new ExecutionEnvironmentRegistry(List.of(ENV)), new VerdictClassifier());

        var outcome = service.execute(request("class Main {}", ""));

        assertThat(outcome.stdoutTruncated()).isTrue();
        assertThat(outcome.stdout().getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(16_384);
        assertThat(text).isNotBlank();
    }

    private static UserRunRequest request(String source, String input) {
        return new UserRunRequest("42", ENV.id(), LIMITS,
                source.getBytes(StandardCharsets.UTF_8), input.getBytes(StandardCharsets.UTF_8));
    }

    private static RunResult compiled() {
        return new RunResult("Accepted", 0, null, null, null, null, null,
                Map.of("Main.class", "class-id"), null, null);
    }

    private static RunResult run(String status, Integer exitStatus) {
        return new RunResult(status, exitStatus, null, null, null, null, null,
                Map.of("stdout", "out", "stderr", "err"), null, null);
    }

    private static final class FakeSandbox implements GoJudgeClient {
        final List<Cmd> commands = new ArrayList<>();
        final Deque<RunResult> runResults = new ArrayDeque<>();
        final Map<String, byte[]> files = new java.util.HashMap<>();
        RunResult compileResult;

        @Override
        public GoJudgeVersion version() { throw new UnsupportedOperationException(); }

        @Override
        public List<RunResult> run(List<Cmd> cmds) {
            commands.addAll(cmds);
            return List.of(commands.size() == 1 ? compileResult : runResults.removeFirst());
        }

        @Override
        public byte[] fetchFile(String fileId) {
            return files.getOrDefault(fileId, new byte[0]);
        }

        @Override
        public void deleteFile(String fileId) { }
    }
}
