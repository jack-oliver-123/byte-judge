package com.jack.bytejudge.problem.validation.infrastructure.executor;

import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactFamily;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.validation.application.command.WriteValidationResultCommand;
import com.jack.bytejudge.problem.validation.application.port.ValidationExecution;
import com.jack.bytejudge.problem.validation.application.port.ValidationExecutor;
import com.jack.bytejudge.problem.validation.application.port.ValidationResultWriter;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.CaseVerdict;
import com.jack.bytejudge.problem.validation.domain.model.ValidationVerdict;
import com.jack.bytejudge.problem.validation.infrastructure.client.JudgeExecutionClient;
import com.jack.bytejudge.problem.validation.infrastructure.client.JudgeExecutionException;
import com.jack.bytejudge.problem.validation.infrastructure.client.JudgeExecutionRequest;
import com.jack.bytejudge.problem.validation.infrastructure.client.JudgeExecutionResponse;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Production executor: turns the frozen snapshot into one judge execution request, then writes the
 * verdicts back through the same state machine the internal result endpoint uses.
 *
 * <p>The dispatch is synchronous — the contract allows it and there is no queue in this slice — so
 * the admin's {@code POST .../validation} returns only after the judge answered. Everything the
 * snapshot needs is read before the call: the program and test data come back from the protected
 * volume verified against their digests, and a read failure ends the round instead of sending
 * different content than the digest describes.
 *
 * <p>A judge refusal (4xx) is a definitive answer that the execution never started, so it is written
 * back as a round-level failure with its own marker. A transport failure, a timeout, a 5xx or an
 * answer that breaks the contract is thrown: the round then fails through the state machine's
 * dispatch-failure path, and no verdict is invented from a missing answer.
 */
public final class HttpValidationExecutor implements ValidationExecutor {

    /** BR-05 defaults, applied where the draft leaves a limit unset. */
    static final int DEFAULT_CPU_TIME_MS = 2_000;
    static final int DEFAULT_WALL_TIME_MS = 5_000;
    static final int DEFAULT_MEMORY_MIB = 512;
    /** Round-level marker for a request the judge refused; no internal detail is included. */
    static final String EXECUTION_REJECTED = "EXECUTION_REJECTED";

    private final ArtifactStore artifacts;
    private final JudgeExecutionClient judge;
    private final ValidationResultWriter results;

    public HttpValidationExecutor(ArtifactStore artifacts, JudgeExecutionClient judge,
                                  ValidationResultWriter results) {
        this.artifacts = artifacts;
        this.judge = judge;
        this.results = results;
    }

    @Override
    public void dispatch(ValidationExecution execution) {
        JudgeExecutionRequest request = buildRequest(execution);
        JudgeExecutionResponse response;
        try {
            response = judge.execute(request, execution.requestId());
        } catch (JudgeExecutionException failure) {
            if (failure.isClientRejection()) {
                results.writeResult(rejected(execution));
                return;
            }
            throw failure;
        }
        results.writeResult(toCommand(execution, response));
    }

    private JudgeExecutionRequest buildRequest(ValidationExecution execution) {
        DraftProgram program = execution.programs().stream()
                .filter(candidate -> candidate.language().name().equals(execution.language()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "The frozen snapshot has no program for " + execution.language()));
        Map<String, Long> sizeByDigest = new HashMap<>();
        for (ArtifactManifest manifest : execution.artifacts()) {
            sizeByDigest.put(manifest.contentDigest(), manifest.byteSize());
        }
        List<JudgeExecutionRequest.Point> points = pointsOf(execution, sizeByDigest);
        return new JudgeExecutionRequest(Long.toString(execution.roundId()),
                Long.toString(execution.problemId()), execution.draftRevision(),
                execution.contentDigest(), execution.language(), execution.environmentId(),
                limitsOf(execution.content()),
                new JudgeExecutionRequest.Program(program.contentDigest(), program.byteSize(),
                        base64(read(program.contentDigest(), program.byteSize()))),
                points);
    }

    /**
     * Pairs every frozen input row with its expected-output row. Sample groups run before hidden
     * ones, each in ascending {@code caseOrder}; an unpaired group cannot be verified and is a
     * snapshot inconsistency, not an empty expected output.
     */
    private List<JudgeExecutionRequest.Point> pointsOf(ValidationExecution execution,
                                                       Map<String, Long> sizeByDigest) {
        Map<String, ValidationExecution.FrozenCase> outputs = new HashMap<>();
        for (ValidationExecution.FrozenCase frozen : execution.cases()) {
            if (!isInput(frozen.kind())) {
                outputs.put(groupKey(frozen), frozen);
            }
        }
        List<Group> groups = new ArrayList<>();
        for (ValidationExecution.FrozenCase frozen : execution.cases()) {
            if (!isInput(frozen.kind())) {
                continue;
            }
            ValidationExecution.FrozenCase output = outputs.get(groupKey(frozen));
            if (output == null) {
                throw new IllegalStateException(
                        "The frozen snapshot has an input without an expected output.");
            }
            groups.add(new Group(frozen.kind().family(), frozen.caseOrder(), frozen, output));
        }
        groups.sort(Comparator.comparing(Group::family).thenComparingInt(Group::caseOrder));
        List<JudgeExecutionRequest.Point> points = new ArrayList<>(groups.size());
        for (int index = 0; index < groups.size(); index++) {
            Group group = groups.get(index);
            points.add(new JudgeExecutionRequest.Point(index + 1, group.family().name(),
                    group.caseOrder(), group.input().caseNo(), group.output().caseNo(),
                    base64(read(group.input().artifactDigest(), sizeByDigest)),
                    base64(read(group.output().artifactDigest(), sizeByDigest))));
        }
        return points;
    }

    private byte[] read(String contentDigest, Map<String, Long> sizeByDigest) {
        Long byteSize = sizeByDigest.get(contentDigest);
        if (byteSize == null) {
            throw new IllegalStateException("The frozen snapshot has no size for a test-data file.");
        }
        return artifacts.read(contentDigest, byteSize);
    }

    private byte[] read(String contentDigest, long byteSize) {
        return artifacts.read(contentDigest, byteSize);
    }

    private static boolean isInput(ArtifactKind kind) {
        return kind == ArtifactKind.SAMPLE_INPUT || kind == ArtifactKind.HIDDEN_INPUT;
    }

    private static String groupKey(ValidationExecution.FrozenCase frozen) {
        return frozen.kind().family().name() + ":" + frozen.caseOrder();
    }

    private static JudgeExecutionRequest.Limits limitsOf(DraftContent content) {
        return new JudgeExecutionRequest.Limits(
                content.timeLimitCpuMs() == null ? DEFAULT_CPU_TIME_MS : content.timeLimitCpuMs(),
                content.timeLimitWallMs() == null ? DEFAULT_WALL_TIME_MS : content.timeLimitWallMs(),
                content.memoryLimitMiB() == null ? DEFAULT_MEMORY_MIB : content.memoryLimitMiB());
    }

    private WriteValidationResultCommand toCommand(ValidationExecution execution,
                                                   JudgeExecutionResponse response) {
        List<JudgeExecutionResponse.Case> reported =
                response.cases() == null ? List.of() : response.cases();
        List<CaseVerdict> verdicts = new ArrayList<>(reported.size());
        for (JudgeExecutionResponse.Case verdict : reported) {
            verdicts.add(new CaseVerdict(verdict.caseNo(), verdictOf(verdict.verdict()),
                    verdict.evidenceSummary(), verdict.failureReason()));
        }
        return new WriteValidationResultCommand(execution.problemId(), execution.roundId(),
                execution.language(), execution.environmentId(), response.executionFailureReason(),
                verdicts, execution.actor(), execution.requestId());
    }

    private WriteValidationResultCommand rejected(ValidationExecution execution) {
        return new WriteValidationResultCommand(execution.problemId(), execution.roundId(),
                execution.language(), execution.environmentId(), EXECUTION_REJECTED, List.of(),
                execution.actor(), execution.requestId());
    }

    /** An unknown verdict name is a broken contract: it must not become a default judgement. */
    private static ValidationVerdict verdictOf(String name) {
        try {
            return ValidationVerdict.valueOf(name);
        } catch (IllegalArgumentException | NullPointerException unknown) {
            throw new IllegalStateException("The judge reported an unknown verdict.");
        }
    }

    private static String base64(byte[] content) {
        return Base64.getEncoder().encodeToString(content);
    }

    private record Group(ArtifactFamily family, int caseOrder,
                         ValidationExecution.FrozenCase input,
                         ValidationExecution.FrozenCase output) {
    }
}
