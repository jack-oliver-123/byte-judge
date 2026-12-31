package com.jack.bytejudge.contest.contest.domain;

import com.jack.bytejudge.contest.contest.domain.AcmRanking.Entry;
import com.jack.bytejudge.contest.contest.domain.AcmRanking.OfficialSubmission;
import com.jack.bytejudge.contest.contest.domain.AcmRanking.ProblemResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** BR-12 and AT-34: first AC, minute rounding, 20-minute wrong tries, ties and 0-AC entrants. */
class AcmRankingTest {
    private static final Instant START = Instant.parse("2026-12-01T10:00:00Z");

    @Test
    void penaltyUsesFirstAcMinutesPlusTwentyPerEarlierWrongVerdict() {
        long p1 = 1000L;
        long p2 = 2000L;
        var rows = List.of(
                sub(1, 10, p1, 1, "WA", 60),       // +20
                sub(2, 10, p1, 1, "TLE", 120),     // +20
                sub(3, 10, p1, 1, "CE", 180),      // no penalty
                sub(4, 10, p1, 1, "AC", 179 * 60 + 59), // floor 179 min
                sub(5, 10, p1, 1, "WA", 200 * 60), // after first AC: no penalty
                sub(6, 10, p2, 2, "AC", 600 * 60 + 1) // 600 min
        );

        var entries = AcmRanking.rank(START, 2, rows);

        assertThat(entries).hasSize(1);
        Entry e = entries.getFirst();
        assertThat(e.userId()).isEqualTo(10L);
        assertThat(e.solved()).isEqualTo(2);
        assertThat(e.penalty()).isEqualTo(179 + 40 + 600);
        assertThat(e.lastAcMs()).isEqualTo(600 * 60_000L + 1000L);
        assertThat(e.rank()).isEqualTo(1);
        assertThat(e.problems()).containsExactly(
                new ProblemResult(1, "SOLVED", 219, START.plusSeconds(179 * 60 + 59)),
                new ProblemResult(2, "SOLVED", 600, START.plusSeconds(600 * 60 + 1)));
    }

    @Test
    void equalScoresTieWithoutBreakingAndUserIdOnlyStabilizesDisplayOrder() {
        var rows = List.of(
                sub(1, 30, 1000L, 1, "AC", 65),
                sub(2, 10, 1000L, 1, "AC", 65),
                sub(3, 20, 1000L, 1, "AC", 65),
                sub(4, 40, 1000L, 1, "WA", 10)); // 0 AC still enters the board

        var entries = AcmRanking.rank(START, 1, rows);

        assertThat(entries).extracting(Entry::userId).containsExactly(10L, 20L, 30L, 40L);
        assertThat(entries).extracting(Entry::rank).containsExactly(1, 1, 1, 4);
        assertThat(entries).extracting(Entry::solved).containsExactly(1L, 1L, 1L, 0L);
        assertThat(entries).extracting(Entry::penalty).containsExactly(1L, 1L, 1L, 0L);
    }

    @Test
    void orderingIsSolvedDescPenaltyAscLastAcMsAsc() {
        var rows = List.of(
                sub(1, 1, 1000L, 1, "AC", 120),   // 1 solved, 2 penalty
                sub(2, 2, 2000L, 2, "AC", 60),    // 1 solved, 1 penalty, lastAc 60s
                sub(3, 3, 1000L, 1, "AC", 60),    // 2 solved, 1 penalty
                sub(4, 3, 2000L, 2, "AC", 60),
                sub(5, 4, 1000L, 1, "AC", 60),    // 2 solved, 1 penalty, tied with user 3
                sub(6, 4, 2000L, 2, "AC", 60),
                sub(7, 5, 1000L, 1, "AC", 61),    // 1 solved, 1 penalty, lastAc 61s
                sub(8, 6, 1000L, 1, "WA", 10),
                sub(9, 6, 1000L, 1, "SE", 20));   // 0 AC with SE still enters

        var entries = AcmRanking.rank(START, 2, rows);

        assertThat(entries).extracting(Entry::userId).containsExactly(3L, 4L, 2L, 5L, 1L, 6L);
        assertThat(entries).extracting(Entry::rank).containsExactly(1, 1, 3, 4, 5, 6);
    }

    @Test
    void firstAcIsChosenByAcceptedAtThenSubmissionIdNotByCompletionOrder() {
        var rows = new ArrayList<>(List.of(
                sub(20, 10, 1000L, 1, "AC", 60),
                sub(10, 10, 1000L, 1, "AC", 60),
                sub(30, 10, 1000L, 1, "WA", 30),
                sub(40, 10, 1000L, 1, "SE", 40)));

        var entries = AcmRanking.rank(START, 1, rows);

        assertThat(entries.getFirst().penalty()).isEqualTo(1 + 20);
        assertThat(entries.getFirst().lastAcMs()).isEqualTo(60_000L);
    }

    private static OfficialSubmission sub(long id, long userId, long problemId, int position,
                                          String verdict, long secondsAfterStart) {
        return new OfficialSubmission(id, userId, problemId, position,
                START.plusSeconds(secondsAfterStart), verdict);
    }
}
