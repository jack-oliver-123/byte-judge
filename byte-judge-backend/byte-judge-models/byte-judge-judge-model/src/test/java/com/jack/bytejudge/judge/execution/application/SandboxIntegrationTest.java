package com.jack.bytejudge.judge.execution.application;

import com.jack.bytejudge.judge.execution.domain.ExecutionOutcome;
import com.jack.bytejudge.judge.execution.domain.ExecutionPoint;
import com.jack.bytejudge.judge.execution.domain.ExecutionRequest;
import com.jack.bytejudge.judge.execution.domain.ExecutionVerdict;
import com.jack.bytejudge.judge.execution.domain.JudgeEnvironment;
import com.jack.bytejudge.judge.execution.domain.ProgramSource;
import com.jack.bytejudge.judge.execution.domain.ResourceLimits;
import com.jack.bytejudge.judge.execution.domain.VerdictClassifier;
import com.jack.bytejudge.judge.sandbox.HttpGoJudgeClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the judge-side execution against a real {@code criyle/go-judge} instance. It is skipped unless
 * the sandbox is started explicitly, because it needs a privileged container with a mounted Linux
 * JDK:
 *
 * <pre>
 * docker run -d --name bj-judge-it --privileged --shm-size=256m \
 *   -p 127.0.0.1:15060:5050 \
 *   -v "&lt;linux-jdk21&gt;:/usr/lib/jvm:ro" \
 *   -v "&lt;repo&gt;/byte-judge-backend/prototype/java21-judge/mount-combined.yaml:/opt/mount.yaml:ro" \
 *   --entrypoint /opt/go-judge \
 *   criyle/go-judge@sha256:f364e32903a4ed8fb8cfb7cc365a8513ac5e7edafa864c34eff94e0ff9e26874 \
 *   -http-addr=:5050 -no-fallback
 *
 * ./mvnw -B -pl byte-judge-models/byte-judge-judge-model -am test \
 *   -Dtest=SandboxIntegrationTest -Dbytejudge.sandbox.it=true \
 *   -Dbytejudge.sandbox.base-url=http://127.0.0.1:15060
 * </pre>
 *
 * <p>Both pools point at the same instance here, so the 256 MiB / 4096 versus 64 MiB / 1024 writable
 * quotas are NOT separated in this run; the container uses the prototype's combined 64 MiB / 1024
 * mount. Windows + Docker Desktop/WSL2 is not a native Linux production kernel.
 */
@EnabledIfSystemProperty(named = "bytejudge.sandbox.it", matches = "true")
class SandboxIntegrationTest {

    private static final String BASE_URL = System.getProperty("bytejudge.sandbox.base-url",
            "http://127.0.0.1:15060");
    private static final ResourceLimits LIMITS = new ResourceLimits(2_000, 5_000, 512);

    private static final String SUM = """
            import java.util.Scanner;

            public class Main {
                public static void main(String[] args) {
                    Scanner scanner = new Scanner(System.in);
                    long a = scanner.nextLong();
                    long b = scanner.nextLong();
                    System.out.println(a + b);
                }
            }
            """;
    private static final String SYNTAX_ERROR = """
            public class Main {
                public static void main(String[] args) {
                    int value = ;
                }
            }
            """;
    private static final String FLOOD = """
            public class Main {
                public static void main(String[] args) {
                    StringBuilder builder = new StringBuilder();
                    for (int index = 0; index < 1_100_000; index++) {
                        builder.append('a');
                    }
                    System.out.print(builder);
                }
            }
            """;

    @Test
    void aRealCompileAndTwoMatchingPointsPass() {
        ExecutionOutcome outcome = execute(environment("/usr/lib/jvm/bin/javac"), SUM, List.of(
                new ExecutionPoint(1, "SAMPLE", 1, 3, 4, utf8("1 2\n"), utf8("3\n")),
                new ExecutionPoint(2, "HIDDEN", 2, 1, 2, utf8("100000000000 200000000000\n"),
                        utf8("  300000000000\t\r\n"))));

        assertThat(outcome.status()).isEqualTo(ExecutionOutcome.PASSED);
        assertThat(outcome.cases()).hasSize(4);
        assertThat(outcome.cases()).allSatisfy(verdict ->
                assertThat(verdict.verdict()).isEqualTo(ExecutionVerdict.AC));
        assertThat(outcome.compile().status()).isEqualTo("Accepted");
        assertThat(outcome.compile().cpuMs()).isNotNull();
        assertThat(outcome.cases().get(0).evidenceSummary()).contains("mem=");
    }

    @Test
    void aWrongAnswerStopsTheRunAfterTheFirstPoint() {
        ExecutionOutcome outcome = execute(environment("/usr/lib/jvm/bin/javac"), SUM, List.of(
                new ExecutionPoint(1, "SAMPLE", 1, 1, 2, utf8("1 2\n"), utf8("4\n")),
                new ExecutionPoint(2, "HIDDEN", 2, 3, 4, utf8("5 6\n"), utf8("11\n"))));

        assertThat(outcome.status()).isEqualTo(ExecutionOutcome.FAILED);
        assertThat(outcome.executionFailureReason()).isNull();
        assertThat(outcome.cases()).hasSize(2);
        assertThat(outcome.cases()).allSatisfy(verdict -> {
            assertThat(verdict.verdict()).isEqualTo(ExecutionVerdict.WA);
            assertThat(verdict.failureReason()).isEqualTo("BR-03 token mismatch");
        });
    }

    @Test
    void aCompileErrorIsReportedWithItsDiagnostic() {
        ExecutionOutcome outcome = execute(environment("/usr/lib/jvm/bin/javac"), SYNTAX_ERROR,
                List.of(new ExecutionPoint(1, "SAMPLE", 1, 1, 2, utf8(""), utf8(""))));

        assertThat(outcome.status()).isEqualTo(ExecutionOutcome.FAILED);
        assertThat(outcome.executionFailureReason()).startsWith(ExecutionOutcome.COMPILE_ERROR);
        assertThat(outcome.compile().diagnostic()).contains("error")
                .doesNotContain("public class Main");
        assertThat(outcome.cases()).isEmpty();
    }

    @Test
    void outputOverTheLimitIsOutputLimitExceeded() {
        ExecutionOutcome outcome = execute(environment("/usr/lib/jvm/bin/javac"), FLOOD,
                List.of(new ExecutionPoint(1, "SAMPLE", 1, 1, 2, utf8(""), utf8(""))));

        assertThat(outcome.status()).isEqualTo(ExecutionOutcome.FAILED);
        // One point reports two rows: its input row and its expected-output row.
        assertThat(outcome.cases()).hasSize(2);
        assertThat(outcome.cases()).allSatisfy(verdict ->
                assertThat(verdict.verdict()).isEqualTo(ExecutionVerdict.OLE));
        assertThat(outcome.cases().get(0).failureReason()).contains("CollectSizeExceeded");
    }

    @Test
    void aMissingCompilerIsAPlatformErrorAndNeverACompileError() {
        ExecutionOutcome outcome = execute(environment("/usr/lib/jvm/bin/javac-missing"), SUM,
                List.of(new ExecutionPoint(1, "SAMPLE", 1, 1, 2, utf8("1 2\n"), utf8("3\n"))));

        assertThat(outcome.status()).isEqualTo(ExecutionOutcome.FAILED);
        assertThat(outcome.executionFailureReason()).startsWith(ExecutionOutcome.ENVIRONMENT_MISSING);
        assertThat(outcome.cases()).isEmpty();
    }

    private static JudgeEnvironment environment(String javacPath) {
        return new JudgeEnvironment("java21-it", javacPath, "/usr/lib/jvm/bin/java", "Main.java",
                "Main", List.of("-XX:+UseSerialGC"), 75);
    }

    private static ExecutionOutcome execute(JudgeEnvironment environment, String source,
                                            List<ExecutionPoint> points) {
        HttpGoJudgeClient client = new HttpGoJudgeClient(URI.create(BASE_URL),
                Duration.ofSeconds(2), Duration.ofSeconds(60));
        ValidationExecutionService service = new ValidationExecutionService(client, client,
                new ExecutionEnvironmentRegistry(List.of(environment)), new VerdictClassifier());
        return service.execute(new ExecutionRequest("1", "1000", 0, "a".repeat(64),
                ExecutionRequest.JAVA_21, environment.id(), LIMITS, new ProgramSource(utf8(source)),
                points));
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
