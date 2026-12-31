package com.jack.bytejudge.submission.submission.history.application;

import com.jack.bytejudge.submission.submission.application.HistoryFilters;
import com.jack.bytejudge.submission.submission.domain.InvalidSubmissionException;
import com.jack.bytejudge.submission.submission.history.application.port.PracticeStatusRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BR-07 personal status across versions/scenarios, and FR-09 half-open boundary validation. */
class HistoryAndPracticeStatusTest {

    @Test
    void practiceStatusAggregatesAcrossVersionsAndScenarios() {
        var repo = new FakeStatusRepo();
        var service = new PracticeStatusService(repo);
        assertThat(service.status(7L, 1000L)).isEqualTo(PracticeStatusService.Status.UNTRIED);

        repo.add(7L, 1000L, "WA");
        assertThat(service.status(7L, 1000L)).isEqualTo(PracticeStatusService.Status.ATTEMPTED);

        repo.add(7L, 1000L, "SE");
        assertThat(service.status(7L, 1000L)).isEqualTo(PracticeStatusService.Status.ATTEMPTED);

        // AC on an older version or in another scenario still marks the problem as passed.
        repo.add(7L, 1000L, "AC");
        assertThat(service.status(7L, 1000L)).isEqualTo(PracticeStatusService.Status.PASSED);
        assertThat(service.status(8L, 1000L)).isEqualTo(PracticeStatusService.Status.UNTRIED);
    }

    @Test
    void statusFilterCombinesWithTheVisibleCatalogue() {
        var repo = new FakeStatusRepo();
        repo.add(7L, 1000L, "WA");
        repo.add(7L, 1001L, "AC");
        var service = new PracticeStatusService(repo);

        assertThat(service.problemsWithStatus(7L, PracticeStatusService.Status.PASSED, List.of(1000L, 1001L, 1002L)))
                .containsExactly(1001L);
        assertThat(service.problemsWithStatus(7L, PracticeStatusService.Status.ATTEMPTED, List.of(1000L, 1001L, 1002L)))
                .containsExactly(1000L);
        assertThat(service.problemsWithStatus(7L, PracticeStatusService.Status.UNTRIED, List.of(1000L, 1001L, 1002L)))
                .containsExactly(1002L);
    }

    @Test
    void halfOpenRangeAndPostContestMappingAreValidated() {
        var filters = HistoryFilters.parse(1000L, "AC", "JAVA_21", "FINISHED", "POST_CONTEST",
                500L, "2026-01-01T00:00:00Z", null);
        assertThat(filters.scenario()).isEqualTo("AFTER_CONTEST");
        assertThat(filters.to()).isNull();

        assertThatThrownBy(() -> HistoryFilters.parse(null, null, null, null, null, null,
                "2026-01-02T00:00:00Z", "2026-01-02T00:00:00Z"))
                .isInstanceOf(InvalidSubmissionException.class);
        assertThatThrownBy(() -> HistoryFilters.parse(null, null, null, null, "AFTER_CONTEST",
                null, null, null)).isInstanceOf(InvalidSubmissionException.class);
        assertThatThrownBy(() -> HistoryFilters.parse(null, null, null, null, null, null,
                "2026-01-02T00:00:00+08:00", null)).isInstanceOf(InvalidSubmissionException.class);
    }

    private static final class FakeStatusRepo implements PracticeStatusRepository {
        final java.util.Map<String, java.util.Set<String>> verdicts = new java.util.HashMap<>();

        void add(long userId, long problemId, String verdict) {
            verdicts.computeIfAbsent(userId + ":" + problemId, k -> new java.util.HashSet<>()).add(verdict);
        }

        @Override
        public Set<String> verdictsFor(long userId, long problemId) {
            return verdicts.getOrDefault(userId + ":" + problemId, Set.of());
        }

        @Override
        public Set<Long> problemIdsWithAny(long userId) {
            Set<Long> ids = new java.util.HashSet<>();
            for (String key : verdicts.keySet()) {
                if (key.startsWith(userId + ":")) ids.add(Long.parseLong(key.substring(key.indexOf(':') + 1)));
            }
            return ids;
        }

        @Override
        public Set<Long> problemIdsWithAc(long userId) {
            Set<Long> ids = new java.util.HashSet<>();
            for (var entry : verdicts.entrySet()) {
                if (entry.getKey().startsWith(userId + ":") && entry.getValue().contains("AC")) {
                    ids.add(Long.parseLong(entry.getKey().substring(entry.getKey().indexOf(':') + 1)));
                }
            }
            return ids;
        }
    }
}
