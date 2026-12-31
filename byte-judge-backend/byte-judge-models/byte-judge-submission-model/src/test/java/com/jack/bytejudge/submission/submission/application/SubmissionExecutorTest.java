package com.jack.bytejudge.submission.submission.application;

import com.jack.bytejudge.submission.submission.application.port.ExecutionMaterial;
import com.jack.bytejudge.submission.submission.application.port.JudgeSubmissionClient;
import com.jack.bytejudge.submission.submission.application.port.ProblemMaterialClient;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository;
import com.jack.bytejudge.submission.submission.domain.VersionConflictException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A formal submission reaches a real verdict only through its verified frozen material. */
class SubmissionExecutorTest {

    @Test
    void acceptedSubmissionBindsTheVerifiedVersionAndGetsAnEffectiveVerdict() {
        var repo = new FakeRepo();
        var material = new FakeMaterial();
        var judge = new FakeJudge(new JudgeSubmissionClient.Verdict("FAILED", "WA", null));
        var executor = new SubmissionExecutor(repo, material, judge);

        assertThat(executor.execute(7L, 1000L, 500L, "JAVA_21", "java21-test", "class Main {}")).isTrue();

        assertThat(material.calls).containsExactly(1000L);
        assertThat(repo.boundVersion).isEqualTo(500L);
        assertThat(judge.calls).hasSize(1);
        assertThat(judge.calls.getFirst().submissionId()).isEqualTo(7L);
        assertThat(judge.calls.getFirst().problemId()).isEqualTo(1000L);
        assertThat(repo.verdict).isEqualTo("WA");
        assertThat(repo.rounds).isEqualTo(1);
    }

    @Test
    void staleReadingVersionIsRejectedWithoutJudgingOrBinding() {
        var repo = new FakeRepo();
        var material = new FakeMaterial();
        var judge = new FakeJudge(new JudgeSubmissionClient.Verdict("PASSED", "AC", null));
        var executor = new SubmissionExecutor(repo, material, judge);

        assertThatThrownBy(() -> executor.execute(7L, 1000L, 3L, "JAVA_21", "java21-test", "class Main {}"))
                .isInstanceOf(VersionConflictException.class);
        assertThat(judge.calls).isEmpty();
        assertThat(repo.boundVersion).isNull();
    }

    @Test
    void replayDoesNotJudgeTheSameSubmissionTwice() {
        var repo = new FakeRepo();
        var material = new FakeMaterial();
        var judge = new FakeJudge(new JudgeSubmissionClient.Verdict("FAILED", "WA", null));
        var executor = new SubmissionExecutor(repo, material, judge);

        assertThat(executor.execute(7L, 1000L, 500L, "JAVA_21", "java21-test", "class Main {}")).isTrue();
        assertThat(executor.execute(7L, 1000L, 500L, "JAVA_21", "java21-test", "class Main {}")).isFalse();

        assertThat(judge.calls).hasSize(1);
        assertThat(repo.rounds).isEqualTo(1);
    }

    @Test
    void judgeFaultNeverWritesAFakeVerdict() {
        var repo = new FakeRepo();
        var material = new FakeMaterial();
        var executor = new SubmissionExecutor(repo, material, (submissionId, problemId, m, source) -> {
            throw new IllegalStateException("judge unreachable");
        });

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> executor.execute(7L, 1000L, 500L, "JAVA_21", "java21-test", "class Main {}"));
        assertThat(repo.verdict).isNull();
        assertThat(repo.rounds).isZero();
    }

    private static ExecutionMaterial material() {
        return new ExecutionMaterial(500L, "a".repeat(64), "JAVA_21", "java21-test",
                2000, 5000, 256, "b".repeat(64), 10L, "c".repeat(64),
                List.of(new ExecutionMaterial.Point("HIDDEN", 1, "aW5wdXQ=", "b3V0cHV0")));
    }

    private record JudgeCall(long submissionId, long problemId) { }

    private static final class FakeMaterial implements ProblemMaterialClient {
        final java.util.List<Long> calls = new java.util.ArrayList<>();

        @Override
        public ExecutionMaterial fetch(long problemId) {
            calls.add(problemId);
            return material();
        }
    }

    private static final class FakeJudge implements JudgeSubmissionClient {
        final java.util.List<JudgeCall> calls = new java.util.ArrayList<>();
        private final Verdict verdict;

        FakeJudge(Verdict verdict) {
            this.verdict = verdict;
        }

        @Override
        public Verdict execute(long submissionId, long problemId, ExecutionMaterial material,
                               String sourceBase64) {
            calls.add(new JudgeCall(submissionId, problemId));
            return verdict;
        }
    }

    private static final class FakeRepo implements SubmissionRepository {
        String verdict;
        Long boundVersion;
        int rounds;

        @Override public java.util.Optional<Long> findByRequestKey(long u, String k) { return java.util.Optional.empty(); }
        @Override public long insert(SubmissionRecord r) { return 0; }
        @Override public boolean bindExecution(long id, long v, String e, Long c) { boundVersion = v; return true; }
        @Override public java.util.Optional<SubmissionRecord> findOwned(long u, long id) { return java.util.Optional.empty(); }
        @Override public List<SubmissionRecord> findPage(long u, HistoryFilters f, long o, int l) { return List.of(); }
        @Override public long count(long u, HistoryFilters f) { return 0; }
        @Override public Aggregate aggregate(long u) { return new Aggregate(0, 0, List.of()); }
        @Override public List<RoundRecord> findRounds(long u, long id) { return List.of(); }
        @Override public boolean complete(long id, String v, String d) { verdict = v; rounds++; return true; }
        @Override public boolean hasRound(long id) { return rounds > 0; }
    }
}
