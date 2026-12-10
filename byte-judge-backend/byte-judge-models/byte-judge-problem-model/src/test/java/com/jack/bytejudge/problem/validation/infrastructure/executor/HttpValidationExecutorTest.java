package com.jack.bytejudge.problem.validation.infrastructure.executor;

import com.jack.bytejudge.problem.admin.application.AdminActor;
import com.jack.bytejudge.problem.admin.domain.model.Difficulty;
import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.domain.ArtifactStorageException;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.validation.application.command.WriteValidationResultCommand;
import com.jack.bytejudge.problem.validation.application.port.ValidationExecution;
import com.jack.bytejudge.problem.validation.application.port.ValidationResultWriter;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.CaseVerdict;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import com.jack.bytejudge.problem.validation.domain.model.ValidationVerdict;
import com.jack.bytejudge.problem.validation.infrastructure.client.JudgeExecutionClient;
import com.jack.bytejudge.problem.validation.infrastructure.client.JudgeExecutionException;
import com.jack.bytejudge.problem.validation.infrastructure.client.JudgeProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Drives the problem-side executor against a local judge stub. The stub plays the judge service's
 * internal endpoint, so these tests cover the whole dispatch contract: what is sent, what is written
 * back, and what happens when the judge is unreachable, slow, refusing or off-contract.
 */
class HttpValidationExecutorTest {

    private static final String CREDENTIAL = "judge-test-credential-0123456789012345678901";
    private static final String PROGRAM_DIGEST = "c".repeat(64);
    private static final String SOURCE = "class Main { public static void main(String[] a) {} }";
    private static final String SAMPLE_INPUT = "1 2\n";
    private static final String SAMPLE_OUTPUT = "3\n";
    private static final String HIDDEN_INPUT = "5 6\n";
    private static final String HIDDEN_OUTPUT = "11\n";

    private final JsonMapper json = JsonMapper.builder().build();
    private final FakeStore store = new FakeStore();
    private final RecordingWriter writer = new RecordingWriter();
    private final List<JsonNode> requests = new ArrayList<>();
    private final List<Map<String, String>> headers = new ArrayList<>();

    private HttpServer stub;
    private int replyStatus = 200;
    private String replyBody = "";
    private long replyDelayMillis;

    @BeforeEach
    void startJudgeStub() throws IOException {
        stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext("/internal/v1/executions", this::handle);
        stub.start();
        store.put(PROGRAM_DIGEST, utf8(SOURCE));
        store.put("1".repeat(64), utf8(SAMPLE_INPUT));
        store.put("2".repeat(64), utf8(SAMPLE_OUTPUT));
        store.put("3".repeat(64), utf8(HIDDEN_INPUT));
        store.put("4".repeat(64), utf8(HIDDEN_OUTPUT));
    }

    @AfterEach
    void stopJudgeStub() {
        stub.stop(0);
    }

    @Test
    void dispatchSendsTheFrozenSnapshotAndWritesBackEveryReportedVerdict() throws Exception {
        replyBody = """
                {"code":0,"data":{"roundId":"42","status":"PASSED","executionFailureReason":null,
                 "cases":[{"caseNo":3,"verdict":"AC","evidenceSummary":"cpu=92ms","failureReason":null},
                          {"caseNo":4,"verdict":"AC","evidenceSummary":"cpu=92ms","failureReason":null},
                          {"caseNo":1,"verdict":"AC","evidenceSummary":"cpu=95ms","failureReason":null},
                          {"caseNo":2,"verdict":"AC","evidenceSummary":"cpu=95ms","failureReason":null}]}}
                """;

        executor(Duration.ofSeconds(5)).dispatch(execution(limits(1000, 2000, 256)));

        JsonNode request = requests.get(0);
        assertThat(request.get("roundId").asString()).isEqualTo("42");
        assertThat(request.get("problemId").asString()).isEqualTo("1000");
        assertThat(request.get("draftRevision").asLong()).isEqualTo(7);
        assertThat(request.get("language").asString()).isEqualTo("JAVA_21");
        assertThat(request.get("environmentId").asString()).isEqualTo("java21-test");
        assertThat(request.get("limits").get("cpuTimeMs").asInt()).isEqualTo(1000);
        assertThat(request.get("limits").get("wallTimeMs").asInt()).isEqualTo(2000);
        assertThat(request.get("limits").get("memoryMiB").asInt()).isEqualTo(256);
        assertThat(decode(request.get("program").get("sourceBase64").asString())).isEqualTo(SOURCE);
        assertThat(request.get("program").get("contentDigest").asString()).isEqualTo(PROGRAM_DIGEST);

        // Sample groups run before hidden ones, and each point carries both frozen case numbers.
        assertThat(request.get("points")).hasSize(2);
        JsonNode sample = request.get("points").get(0);
        assertThat(sample.get("family").asString()).isEqualTo("SAMPLE");
        assertThat(sample.get("inputCaseNo").asInt()).isEqualTo(3);
        assertThat(sample.get("expectedOutputCaseNo").asInt()).isEqualTo(4);
        assertThat(decode(sample.get("inputBase64").asString())).isEqualTo(SAMPLE_INPUT);
        assertThat(decode(sample.get("expectedOutputBase64").asString())).isEqualTo(SAMPLE_OUTPUT);
        JsonNode hidden = request.get("points").get(1);
        assertThat(hidden.get("family").asString()).isEqualTo("HIDDEN");
        assertThat(hidden.get("inputCaseNo").asInt()).isEqualTo(1);
        assertThat(hidden.get("expectedOutputCaseNo").asInt()).isEqualTo(2);

        assertThat(headers.get(0)).containsEntry("X-Internal-Service", "problem")
                .containsEntry("X-Internal-Credential", CREDENTIAL);

        WriteValidationResultCommand command = writer.commands.get(0);
        assertThat(command.problemId()).isEqualTo(1000L);
        assertThat(command.roundId()).isEqualTo(42L);
        assertThat(command.language()).isEqualTo("JAVA_21");
        assertThat(command.environmentId()).isEqualTo("java21-test");
        assertThat(command.executionFailureReason()).isNull();
        assertThat(command.cases()).extracting(CaseVerdict::caseNo).containsExactly(3, 4, 1, 2);
        assertThat(command.cases()).allSatisfy(verdict ->
                assertThat(verdict.verdict()).isEqualTo(ValidationVerdict.AC));
        assertThat(command.actor()).isEqualTo(new AdminActor(9L, "admin"));
        assertThat(command.requestId()).isEqualTo("request-1");
    }

    @Test
    void unspecifiedDraftLimitsFallBackToTheBr05Defaults() {
        replyBody = """
                {"code":0,"data":{"roundId":"42","status":"PASSED","cases":[]}}
                """;

        executor(Duration.ofSeconds(5)).dispatch(execution(limits(null, null, null)));

        JsonNode limits = requests.get(0).get("limits");
        assertThat(limits.get("cpuTimeMs").asInt()).isEqualTo(2_000);
        assertThat(limits.get("wallTimeMs").asInt()).isEqualTo(5_000);
        assertThat(limits.get("memoryMiB").asInt()).isEqualTo(512);
    }

    @Test
    void anUnreachableJudgeFailsTheDispatchWithoutWritingAnyVerdict() throws IOException {
        int closedPort;
        try (ServerSocket probe = new ServerSocket(0)) {
            closedPort = probe.getLocalPort();
        }
        HttpValidationExecutor executor = executorForPort(closedPort, Duration.ofSeconds(1));

        JudgeExecutionException failure = catchThrowableOfType(
                () -> executor.dispatch(execution(limits(1000, 2000, 256))),
                JudgeExecutionException.class);

        assertThat(failure).isNotNull();
        assertThat(failure.httpStatus()).isEqualTo(JudgeExecutionException.NO_HTTP_STATUS);
        assertThat(writer.commands).isEmpty();
    }

    @Test
    void aJudgeThatDoesNotAnswerInTimeFailsTheDispatchWithoutWritingAnyVerdict() {
        replyBody = """
                {"code":0,"data":{"roundId":"42","status":"PASSED","cases":[]}}
                """;
        replyDelayMillis = 1_500;

        JudgeExecutionException failure = catchThrowableOfType(
                () -> executor(Duration.ofMillis(300)).dispatch(execution(limits(1000, 2000, 256))),
                JudgeExecutionException.class);

        assertThat(failure).isNotNull();
        assertThat(failure.httpStatus()).isEqualTo(JudgeExecutionException.NO_HTTP_STATUS);
        assertThat(writer.commands).isEmpty();
    }

    @Test
    void aServerErrorIsNotTurnedIntoAVerdict() {
        replyStatus = 503;
        replyBody = "{\"code\":50300,\"data\":null}";

        JudgeExecutionException failure = catchThrowableOfType(
                () -> executor(Duration.ofSeconds(5)).dispatch(execution(limits(1000, 2000, 256))),
                JudgeExecutionException.class);

        assertThat(failure).isNotNull();
        assertThat(failure.httpStatus()).isEqualTo(503);
        assertThat(failure.isClientRejection()).isFalse();
        assertThat(writer.commands).isEmpty();
    }

    @Test
    void aRefusedRequestIsWrittenBackAsARoundLevelFailure() {
        replyStatus = 400;
        replyBody = "{\"code\":40000,\"data\":null}";

        executor(Duration.ofSeconds(5)).dispatch(execution(limits(1000, 2000, 256)));

        WriteValidationResultCommand command = writer.commands.get(0);
        assertThat(command.executionFailureReason())
                .isEqualTo(HttpValidationExecutor.EXECUTION_REJECTED);
        assertThat(command.cases()).isEmpty();
    }

    @Test
    void aVerdictOutsideTheFrozenSetIsRejectedInsteadOfBeingStored() {
        replyBody = """
                {"code":0,"data":{"roundId":"42","status":"FAILED",
                 "cases":[{"caseNo":3,"verdict":"NOT_RUN","evidenceSummary":null,"failureReason":null}]}}
                """;

        IllegalStateException failure = catchThrowableOfType(
                () -> executor(Duration.ofSeconds(5)).dispatch(execution(limits(1000, 2000, 256))),
                IllegalStateException.class);

        assertThat(failure).isNotNull();
        assertThat(writer.commands).isEmpty();
    }

    @Test
    void unreadableTestDataStopsTheDispatchBeforeTheJudgeIsCalled() {
        store.failOn("2".repeat(64));

        ArtifactStorageException failure = catchThrowableOfType(
                () -> executor(Duration.ofSeconds(5)).dispatch(execution(limits(1000, 2000, 256))),
                ArtifactStorageException.class);

        assertThat(failure).isNotNull();
        assertThat(requests).isEmpty();
        assertThat(writer.commands).isEmpty();
    }

    private HttpValidationExecutor executor(Duration readTimeout) {
        return executorForPort(stub.getAddress().getPort(), readTimeout);
    }

    private HttpValidationExecutor executorForPort(int port, Duration readTimeout) {
        LoadBalancerClient balancer = mock(LoadBalancerClient.class);
        when(balancer.choose("byte-judge-judge-model")).thenReturn(new DefaultServiceInstance("judge",
                "byte-judge-judge-model", "127.0.0.1", port, false));
        JudgeProperties properties = new JudgeProperties("byte-judge-judge-model", "problem",
                CREDENTIAL, Duration.ofSeconds(1), readTimeout);
        return new HttpValidationExecutor(store,
                new JudgeExecutionClient(balancer, properties, properties.caller(),
                        properties.credential()),
                writer);
    }

    private void handle(HttpExchange exchange) throws IOException {
        requests.add(json.readTree(exchange.getRequestBody().readAllBytes()));
        Map<String, String> received = new HashMap<>();
        received.put("X-Internal-Service", exchange.getRequestHeaders().getFirst("X-Internal-Service"));
        received.put("X-Internal-Credential",
                exchange.getRequestHeaders().getFirst("X-Internal-Credential"));
        headers.add(received);
        if (replyDelayMillis > 0) {
            try {
                Thread.sleep(replyDelayMillis);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        byte[] body = utf8(replyBody);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(replyStatus, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (OutputStream responseBody = exchange.getResponseBody()) {
                responseBody.write(body);
            }
        }
        exchange.close();
    }

    /**
     * A snapshot shaped exactly like {@code ValidationService.start} freezes it: the case numbers
     * follow the kind-name ordering, so the sample pair is 3/4 and the hidden pair is 1/2.
     */
    private static ValidationExecution execution(DraftContent content) {
        List<ValidationExecution.FrozenCase> cases = List.of(
                new ValidationExecution.FrozenCase(1, ArtifactKind.HIDDEN_INPUT, 2, 0, "3".repeat(64)),
                new ValidationExecution.FrozenCase(2, ArtifactKind.HIDDEN_OUTPUT, 2, 0, "4".repeat(64)),
                new ValidationExecution.FrozenCase(3, ArtifactKind.SAMPLE_INPUT, 1, 0, "1".repeat(64)),
                new ValidationExecution.FrozenCase(4, ArtifactKind.SAMPLE_OUTPUT, 1, 0, "2".repeat(64)));
        List<ArtifactManifest> artifacts = List.of(
                new ArtifactManifest(1L, "3".repeat(64), HIDDEN_INPUT.length(), "hidden.in",
                        ArtifactKind.HIDDEN_INPUT, 2, 0),
                new ArtifactManifest(2L, "4".repeat(64), HIDDEN_OUTPUT.length(), "hidden.out",
                        ArtifactKind.HIDDEN_OUTPUT, 2, 0),
                new ArtifactManifest(3L, "1".repeat(64), SAMPLE_INPUT.length(), "sample.in",
                        ArtifactKind.SAMPLE_INPUT, 1, 0),
                new ArtifactManifest(4L, "2".repeat(64), SAMPLE_OUTPUT.length(), "sample.out",
                        ArtifactKind.SAMPLE_OUTPUT, 1, 0));
        List<DraftProgram> programs = List.of(new DraftProgram(31L, 22L, ValidationLanguage.JAVA_21,
                PROGRAM_DIGEST, SOURCE.length(), "Validation.java", Instant.EPOCH));
        return new ValidationExecution(42L, 1000L, 22L, 7L, "9".repeat(64), "JAVA_21",
                "java21-test", content, artifacts, programs, cases, new AdminActor(9L, "admin"),
                "request-1");
    }

    private static DraftContent limits(Integer cpuMs, Integer wallMs, Integer memoryMiB) {
        return DraftContent.of("Two Sum", "statement", "input", "output", Difficulty.EASY,
                List.of("tag"), cpuMs, wallMs, memoryMiB);
    }

    private static String decode(String base64) {
        return new String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8);
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    /** Content-addressed store stub: read verifies the digest exactly like the filesystem adapter. */
    private static final class FakeStore implements ArtifactStore {
        private final Map<String, byte[]> objects = new HashMap<>();
        private final List<String> failing = new ArrayList<>();

        void put(String digest, byte[] content) {
            objects.put(digest, content);
        }

        void failOn(String digest) {
            failing.add(digest);
        }

        @Override
        public StoredArtifact store(InputStream content) {
            throw new UnsupportedOperationException("store is not used by this test");
        }

        @Override
        public byte[] read(String contentDigest, long expectedByteSize) {
            if (failing.contains(contentDigest)) {
                throw new ArtifactStorageException("The artifact object cannot be read.");
            }
            byte[] content = objects.get(contentDigest);
            if (content == null || content.length != expectedByteSize) {
                throw new ArtifactStorageException("The artifact object is missing.");
            }
            return content.clone();
        }
    }

    private static final class RecordingWriter implements ValidationResultWriter {
        private final List<WriteValidationResultCommand> commands = new ArrayList<>();

        @Override
        public void writeResult(WriteValidationResultCommand command) {
            commands.add(command);
        }
    }
}
