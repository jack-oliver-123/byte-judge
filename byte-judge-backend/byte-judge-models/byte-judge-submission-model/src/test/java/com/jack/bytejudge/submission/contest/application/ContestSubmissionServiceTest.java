package com.jack.bytejudge.submission.contest.application;

import com.jack.bytejudge.submission.contest.application.port.ContestMaterialClient;
import com.jack.bytejudge.submission.contest.application.port.ContestSubmissionRepository;
import com.jack.bytejudge.submission.contest.application.port.ContestSubmissionRepository.ContestSubmissionRow;
import com.jack.bytejudge.submission.contest.domain.ContestSubmissionRejectedException;
import com.jack.bytejudge.submission.submission.application.port.ExecutionMaterial;
import com.jack.bytejudge.submission.submission.application.port.JudgeSubmissionClient;
import com.jack.bytejudge.submission.submission.domain.RequestKeyConflictException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AT-33/35/40: trusted contest admission, boundary, frozen version, retry and rejudge. */
class ContestSubmissionServiceTest {
    private static final Instant START = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant END = Instant.parse("2026-12-01T12:00:00Z");
    private static final String ENV = "java21-temurin-21.0.11";

    private final FakeContestSubmissionRepo repo = new FakeContestSubmissionRepo();
    private final FakeMaterialClient materials = new FakeMaterialClient();
    private final RecordingJudge judge = new RecordingJudge();
    private final ContestSubmissionService service =
            new ContestSubmissionService(repo, materials, judge);

    @Test
    void acceptsWithinHalfOpenWindowRejectsAtEndAndExactRetryAfterEndReturnsOriginal() {
        repo.clock = START;
        var accepted = service.accept(cmd("CONTEST", "key-1"));
        assertThat(accepted.acceptedAt()).isEqualTo(START);
        assertThat(accepted.verifiedVersionId()).isEqualTo(500L);
        assertThat(repo.rows).hasSize(1);
        assertThat(repo.rows.getFirst().scenario()).isEqualTo("CONTEST");
        assertThat(repo.rows.getFirst().contestId()).isEqualTo(100L);
        assertThat(repo.rows.getFirst().verifiedVersionId()).isEqualTo(500L);
        assertThat(repo.rows.getFirst().resultRevision()).isEqualTo(1);
        assertThat(judge.calls).hasSize(1);

        repo.clock = END.minusMillis(1);
        service.accept(cmd("CONTEST", "key-2"));

        repo.clock = END;
        assertThatThrownBy(() -> service.accept(cmd("CONTEST", "key-3")))
                .isInstanceOf(ContestSubmissionRejectedException.class)
                .satisfies(e -> assertThat(((ContestSubmissionRejectedException) e).reason())
                        .isEqualTo("REGISTRATION_CLOSED"))
                .hasMessageContaining("已截止");
        var differentPayload = new ContestSubmissionService.AcceptCommand(100L, 42L, 1000L, 1,
                500L, "JAVA_21", ENV, "class Other {}", "key-1", "CONTEST", START, END);
        assertThatThrownBy(() -> service.accept(differentPayload))
                .isInstanceOf(RequestKeyConflictException.class);
        var retry = service.accept(cmd("CONTEST", "key-1"));
        assertThat(retry.submissionId()).isEqualTo(accepted.submissionId());
        assertThat(judge.calls).hasSize(2); // no new execution for the retry
    }

    @Test
    void frozenVersionMismatchAndPostContestBeforeEndAreRejected() {
        repo.clock = START.plusSeconds(60);
        var mismatched = cmd("CONTEST", "key-v");
        materials.versionId = 501L;
        assertThatThrownBy(() -> service.accept(mismatched))
                .isInstanceOf(ContestSubmissionRejectedException.class)
                .satisfies(e -> assertThat(((ContestSubmissionRejectedException) e).reason())
                        .isEqualTo("VERSION_CONFLICT"));
        materials.versionId = 500L;

        assertThatThrownBy(() -> service.accept(cmd("POST_CONTEST", "key-early")))
                .isInstanceOf(ContestSubmissionRejectedException.class)
                .satisfies(e -> assertThat(((ContestSubmissionRejectedException) e).reason())
                        .isEqualTo("PROBLEM_NOT_OPEN"));

        repo.clock = END;
        var practice = service.accept(cmd("POST_CONTEST", "key-after"));
        assertThat(repo.rows.getLast().scenario()).isEqualTo("AFTER_CONTEST");
        assertThat(practice.verifiedVersionId()).isEqualTo(500L);
        assertThat(service.snapshot(100L).submissions()).isEmpty(); // POST_CONTEST never enters official board
    }

    @Test
    void authoritySnapshotAndRejudgeIncrementResultRevision() {
        repo.clock = START.plusSeconds(30);
        long id = service.accept(cmd("CONTEST", "key-ac")).submissionId();
        judge.verdict = "WA";
        service.accept(cmd("CONTEST", "key-wa"));
        assertThat(service.snapshot(100L).submissions()).hasSize(2);
        assertThat(service.snapshot(100L).activeCount()).isZero();

        assertThat(service.rejudge(100L, id, "AC")).isTrue();
        var official = service.snapshot(100L).submissions();
        assertThat(official.stream().filter(r -> r.submissionId() == id).findFirst().orElseThrow()
                .effectiveVerdict()).isEqualTo("AC");
        assertThat(official.stream().filter(r -> r.submissionId() == id).findFirst().orElseThrow()
                .resultRevision()).isEqualTo(2L);
        assertThat(service.rejudge(100L, 999L, "AC")).isFalse();
    }

    private static ContestSubmissionService.AcceptCommand cmd(String scenario, String key) {
        return new ContestSubmissionService.AcceptCommand(100L, 42L, 1000L, 1, 500L, "JAVA_21",
                ENV, "class Main {}", key, scenario, START, END);
    }

    private static final class FakeContestSubmissionRepo implements ContestSubmissionRepository {
        Instant clock = START;
        long next = 700L;
        final List<ContestSubmissionRow> rows = new ArrayList<>();
        final Map<String, ContestSubmissionRow> byKey = new HashMap<>();

        @Override public Instant serverTime() { return clock; }
        @Override public Optional<ContestSubmissionRow> findByRequestKey(long userId, String key) {
            return Optional.ofNullable(byKey.get(userId + ":" + key));
        }
        @Override public long insert(ContestSubmissionRow row) {
            long id = next++;
            var stored = new ContestSubmissionRow(id, row.userId(), row.problemId(), row.readVersionId(),
                    row.environmentId(), row.language(), row.sourceCode(), row.requestKey(),
                    row.payloadDigest(), row.scenario(), row.contestId(), row.verifiedVersionId(),
                    row.verifiedEnvironmentId(), row.status(), row.effectiveVerdict(),
                    row.resultRevision(), clock);
            rows.add(stored);
            byKey.put(stored.userId() + ":" + stored.requestKey(), stored);
            return id;
        }
        @Override public boolean complete(long id, String verdict, String diagnostics) {
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).id() == id) {
                    var r = rows.get(i);
                    rows.set(i, new ContestSubmissionRow(r.id(), r.userId(), r.problemId(),
                            r.readVersionId(), r.environmentId(), r.language(), r.sourceCode(),
                            r.requestKey(), r.payloadDigest(), r.scenario(), r.contestId(),
                            r.verifiedVersionId(), r.verifiedEnvironmentId(), "FINISHED", verdict,
                            r.resultRevision() + 1, r.createdAt()));
                    return true;
                }
            }
            return false;
        }
        @Override public boolean reviseOfficial(long contestId, long id, String verdict) {
            for (int i = 0; i < rows.size(); i++) {
                var r = rows.get(i);
                if (r.id() == id && r.contestId() == contestId && "CONTEST".equals(r.scenario())
                        && "FINISHED".equals(r.status())) {
                    rows.set(i, new ContestSubmissionRow(r.id(), r.userId(), r.problemId(),
                            r.readVersionId(), r.environmentId(), r.language(), r.sourceCode(),
                            r.requestKey(), r.payloadDigest(), r.scenario(), r.contestId(),
                            r.verifiedVersionId(), r.verifiedEnvironmentId(), "FINISHED", verdict,
                            r.resultRevision() + 1, r.createdAt()));
                    return true;
                }
            }
            return false;
        }
        @Override public List<ContestSubmissionRow> findOfficial(long contestId) {
            return rows.stream().filter(r -> r.contestId() == contestId
                    && "CONTEST".equals(r.scenario())).toList();
        }
        @Override public int countActiveOfficial(long contestId) { return 0; }
        @Override public long sumResultRevision(long contestId) {
            return findOfficial(contestId).stream().mapToLong(ContestSubmissionRow::resultRevision).sum();
        }
    }

    private static final class FakeMaterialClient implements ContestMaterialClient {
        long versionId = 500L;
        @Override public ContestMaterial fetch(long contestId, int position, long versionId) {
            return new ContestMaterial(this.versionId, "JAVA_21", ENV, "d".repeat(64),
                    2000, 5000, 256, "a".repeat(64), 10, "cHJvZ3JhbQ==",
                    List.of(new Point("HIDDEN", 1, "U0VDUkVUX0lOUFVU",
                            "U0VDUkVUX09VVFBVVA==", "b".repeat(64), "c".repeat(64))));
        }
    }

    private static final class RecordingJudge implements JudgeSubmissionClient {
        String verdict = "AC";
        final List<ExecutionMaterial> calls = new ArrayList<>();
        @Override public Verdict execute(long id, long problemId, ExecutionMaterial material,
                                         String sourceBase64) {
            calls.add(material);
            return new Verdict("PASSED", verdict, null);
        }
    }
}
