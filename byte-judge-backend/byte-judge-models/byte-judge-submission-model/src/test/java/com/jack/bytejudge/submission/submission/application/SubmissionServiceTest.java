package com.jack.bytejudge.submission.submission.application;

import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository.RoundRecord;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository.SubmissionRecord;
import com.jack.bytejudge.submission.submission.domain.InvalidSubmissionException;
import com.jack.bytejudge.submission.submission.domain.RequestKeyConflictException;
import com.jack.bytejudge.submission.submission.domain.SubmissionNotFoundException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BR-06 idempotency, ownership and BR-07 statistics are pure rules, tested without storage. */
class SubmissionServiceTest {

    @Test
    void sameKeyAndPayloadReturnsTheOriginalSubmission() {
        var repo = new FakeRepo();
        var service = new SubmissionService(repo);
        long first = accept(service, "key-1", "source-A");

        long retry = accept(service, "key-1", "source-A");

        assertThat(retry).isEqualTo(first);
        assertThat(repo.rows).hasSize(1);
    }

    @Test
    void sameKeyWithDifferentPayloadIsAConflictAndDoesNotOverwrite() {
        var repo = new FakeRepo();
        var service = new SubmissionService(repo);
        long first = accept(service, "key-1", "source-A");

        assertThatThrownBy(() -> accept(service, "key-1", "source-B"))
                .isInstanceOf(RequestKeyConflictException.class);
        assertThat(repo.rows).hasSize(1);
        assertThat(repo.rows.getFirst().id).isEqualTo(first);
        assertThat(repo.rows.getFirst().sourceCode).isEqualTo("source-A");
    }

    @Test
    void invalidSourceOrLanguageNeverReachesTheRepository() {
        var repo = new FakeRepo();
        var service = new SubmissionService(repo);
        assertThatThrownBy(() -> service.accept(1L, 1000L, 1L, "CPP_17", "env", "code", "k", null))
                .isInstanceOf(InvalidSubmissionException.class);
        assertThatThrownBy(() -> service.accept(1L, 1000L, 1L, "JAVA_21", "env", "x".repeat(65537), "k", null))
                .isInstanceOf(InvalidSubmissionException.class);
        assertThat(repo.rows).isEmpty();
    }

    @Test
    void foreignSubmissionIsIndistinguishableFromMissing() {
        var repo = new FakeRepo();
        var service = new SubmissionService(repo);
        long id = accept(service, "key-1", "source-A");
        assertThatThrownBy(() -> service.detail(2L, id)).isInstanceOf(SubmissionNotFoundException.class);
        assertThatThrownBy(() -> service.rounds(2L, id)).isInstanceOf(SubmissionNotFoundException.class);
    }

    @Test
    void statisticsCountOnlyEffectiveAcAndDeduplicatePassedProblems() {
        var repo = new FakeRepo();
        var service = new SubmissionService(repo);
        accept(service, "k1", "s1");
        accept(service, "k2", "s2");
        repo.rows.get(0).verdict = "AC";
        repo.rows.get(1).verdict = "AC";
        repo.rows.get(1).problemId = 1000L; // same problem as row 0

        var stats = service.statistics(1L);

        assertThat(stats.submissions()).isEqualTo(2);
        assertThat(stats.accepted()).isEqualTo(2);
        assertThat(stats.passedProblems()).isEqualTo(1);
        assertThat(stats.passedProblemIds()).containsExactly(1000L);
    }

    @Test
    void publicPracticeRouteRejectsContestScenariosAndNeverStoresContestContext() {
        var repo = new FakeRepo();
        var service = new SubmissionService(repo);
        assertThatThrownBy(() -> service.accept(1L, 1000L, 1L, "JAVA_21", "env", "code", "k", "CONTEST"))
                .isInstanceOf(InvalidSubmissionException.class)
                .hasMessageContaining("scenario");
        assertThatThrownBy(() -> service.accept(1L, 1000L, 1L, "JAVA_21", "env", "code", "k", "AFTER_CONTEST"))
                .isInstanceOf(InvalidSubmissionException.class)
                .hasMessageContaining("scenario");
        assertThat(repo.rows).isEmpty();
    }

    private static long accept(SubmissionService service, String key, String source) {
        return service.accept(1L, 1000L, 1L, "JAVA_21", "env", source, key, null);
    }

    private static final class FakeRepo implements SubmissionRepository {
        final List<MutableRow> rows = new ArrayList<>();
        final Map<Long, Long> ids = new HashMap<>();
        long next = 100L;

        @Override
        public Optional<Long> findByRequestKey(long userId, String requestKey) {
            return rows.stream().filter(r -> r.userId == userId && r.requestKey.equals(requestKey))
                    .map(r -> r.id).findFirst();
        }

        @Override
        public long insert(SubmissionRecord record) {
            long id = next++;
            ids.put(id, record.userId());
            rows.add(new MutableRow(id, record.userId(), record.problemId(), record.sourceCode(),
                    record.requestKey(), record.payloadDigest(), record.scenario(), null));
            return id;
        }

        @Override
        public Optional<SubmissionRecord> findOwned(long userId, long submissionId) {
            if (!ids.containsKey(submissionId) || ids.get(submissionId) != userId) {
                return Optional.empty();
            }
            return rows.stream().filter(r -> r.id == submissionId).findFirst().map(MutableRow::toRecord);
        }

        @Override
        public boolean bindExecution(long submissionId, long versionId, String environmentId,
                                     Long contestId) {
            return true;
        }

        @Override
        public List<SubmissionRecord> findPage(long userId,
                                               com.jack.bytejudge.submission.submission.application.HistoryFilters f,
                                               long offset, int limit) {
            return rows.stream().filter(r -> r.userId == userId)
                    .filter(r -> f.problemId() == null || r.problemId == f.problemId())
                    .filter(r -> f.verdict() == null || f.verdict().equals(r.verdict))
                    .map(MutableRow::toRecord).toList();
        }

        @Override
        public long count(long userId,
                          com.jack.bytejudge.submission.submission.application.HistoryFilters f) {
            return findPage(userId, f, 0, Integer.MAX_VALUE).size();
        }

        @Override
        public Aggregate aggregate(long userId) {
            List<SubmissionRecord> all = findPage(userId, HistoryFilters.parse(null, null, null,
                    null, null, null, null, null), 0L, Integer.MAX_VALUE);
            List<Long> passed = all.stream().filter(r -> "AC".equals(r.effectiveVerdict()))
                    .map(SubmissionRecord::problemId).distinct().toList();
            long accepted = all.stream().filter(r -> "AC".equals(r.effectiveVerdict())).count();
            return new Aggregate(all.size(), accepted, passed);
        }

        @Override
        public List<RoundRecord> findRounds(long userId, long submissionId) {
            return List.of();
        }

        @Override
        public boolean complete(long submissionId, String verdict, String diagnostics) {
            for (MutableRow row : rows) {
                if (row.id == submissionId) {
                    row.verdict = verdict;
                    row.rounds++;
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean hasRound(long submissionId) {
            return rows.stream().anyMatch(r -> r.id == submissionId && r.rounds > 0);
        }
    }

    private static final class MutableRow {
        final long id;
        final long userId;
        long problemId;
        final String sourceCode;
        final String requestKey;
        final String payloadDigest;
        final String scenario;
        String verdict;
        int rounds;

        MutableRow(long id, long userId, long problemId, String sourceCode, String requestKey,
                   String payloadDigest, String scenario, String verdict) {
            this.id = id;
            this.userId = userId;
            this.problemId = problemId;
            this.sourceCode = sourceCode;
            this.requestKey = requestKey;
            this.payloadDigest = payloadDigest;
            this.scenario = scenario;
            this.verdict = verdict;
        }

        SubmissionRecord toRecord() {
            return new SubmissionRecord(id, userId, problemId, 1L, "env", "JAVA_21", sourceCode,
                    requestKey, payloadDigest, scenario, null, 500L, "env", "FINISHED", verdict,
                    java.time.Instant.parse("2026-01-01T00:00:00Z"));
        }
    }
}
