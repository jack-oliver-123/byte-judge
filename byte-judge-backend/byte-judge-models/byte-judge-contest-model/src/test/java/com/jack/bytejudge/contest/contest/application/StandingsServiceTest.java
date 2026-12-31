package com.jack.bytejudge.contest.contest.application;

import com.jack.bytejudge.contest.contest.application.port.MessageDeliveryClient;
import com.jack.bytejudge.contest.contest.application.port.SubmissionServiceClient;
import com.jack.bytejudge.contest.contest.application.port.SubmissionServiceClient.AuthoritativeSnapshot;
import com.jack.bytejudge.contest.contest.application.port.SubmissionServiceClient.OfficialRow;
import com.jack.bytejudge.contest.contest.application.port.UserDirectoryClient;
import com.jack.bytejudge.contest.contest.domain.ContestMaterial;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException.Reason;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AT-34/35/40: ACM ties, realtime board, settlement barrier, rejudge correction and safe fields. */
class StandingsServiceTest {
    private static final Instant START = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant END = Instant.parse("2026-12-01T12:00:00Z");
    private static final String ENV = "java21-temurin-21.0.11";

    private final FakeContestRepository repo = new FakeContestRepository();
    private final MutableSubmissionClient submissions = new MutableSubmissionClient(repo);
    private final RecordingDeliveries deliveries = new RecordingDeliveries();
    private final NotificationOutbox outbox = new NotificationOutbox(repo, deliveries);
    private final ContestService contests = new ContestService(repo, outbox);
    private final StandingsService standings = new StandingsService(repo, submissions,
            ids -> ids.stream().collect(java.util.stream.Collectors.toMap(
                    id -> id, id -> "昵称" + id)), outbox);

    @Test
    void realtimeBoardIsTieAwareAndSettlementWaitsForActiveRounds() {
        long id = publish();
        contests.register(id, 10L);
        contests.register(id, 20L);
        contests.register(id, 30L);
        submissions.rows.addAll(List.of(
                row(1, 10, 1000, "AC", 60),
                row(2, 20, 1000, "AC", 60),
                row(3, 30, 1000, "AC", 120)));

        repo.clock = START.minusSeconds(1);
        assertThatThrownBy(() -> standings.standings(id))
                .isInstanceOf(ContestRejectedException.class)
                .satisfies(e -> assertThat(((ContestRejectedException) e).reason())
                        .isEqualTo(Reason.PROBLEM_NOT_OPEN));

        repo.clock = START.plusSeconds(300);
        var live = standings.standings(id);
        assertThat(live.settlementStatus()).isEqualTo("UNSETTLED");
        assertThat(live.entries()).extracting("rank").containsExactly(1, 1, 3);
        assertThat(live.entries()).extracting("userId").containsExactly("10", "20", "30");
        assertThat(live.entries()).extracting("nickname").containsExactly("昵称10", "昵称20", "昵称30");
        String json = tools.jackson.databind.json.JsonMapper.builder().build()
                .writeValueAsString(live);
        assertThat(json).doesNotContain("sourceCode", "phone", "SECRET_INPUT", "materialJson");

        repo.clock = END;
        submissions.activeCount = 1;
        assertThat(standings.standings(id).settlementStatus()).isEqualTo("SETTLING");
        assertThat(deliveries.ofType("SETTLED")).isEmpty();

        submissions.activeCount = 0;
        var settled = standings.standings(id);
        assertThat(settled.settlementStatus()).isEqualTo("SETTLED");
        assertThat(deliveries.ofType("SETTLED")).containsExactlyInAnyOrder(
                "10|SETTLED|" + id + "|1",
                "20|SETTLED|" + id + "|1",
                "30|SETTLED|" + id + "|1");
        assertThat(standings.standings(id).settlementStatus()).isEqualTo("SETTLED");
        assertThat(deliveries.ofType("SETTLED")).hasSize(3); // no duplicate settlement notice
    }

    @Test
    void rejudgeAfterSettlementCorrectsBoardAndEmitsRejudgedNotice() {
        long id = publish();
        contests.register(id, 10L);
        contests.register(id, 20L);
        submissions.rows.addAll(List.of(row(1, 10, 1000, "AC", 60), row(2, 20, 1000, "AC", 120)));
        repo.clock = END;
        standings.standings(id);
        assertThat(deliveries.ofType("SETTLED")).hasSize(2);

        // Effective rejudge of submission 1 from AC to WA: rank flips, user 10 was affected.
        submissions.rows.set(0, row(1, 10, 1000, "WA", 60));
        submissions.resultRevision += 10;
        var corrected = standings.standings(id);

        assertThat(corrected.settlementStatus()).isEqualTo("SETTLED");
        assertThat(corrected.entries()).extracting("userId").containsExactly("20", "10");
        assertThat(corrected.entries()).extracting("rank").containsExactly(1, 2);
        assertThat(deliveries.ofType("REJUDGED")).contains("10|REJUDGED|" + id + "|2");
        assertThat(repo.findContest(id).orElseThrow().settlementRevision()).isEqualTo(2L);
    }

    @Test
    void postContestPracticeNeverEntersOfficialBoard() {
        long id = publish();
        submissions.rows.add(new OfficialRow(9L, 77L, 1000L, 500L, END.plusSeconds(60),
                "AFTER_CONTEST", "FINISHED", "AC", 1));
        repo.clock = END;
        var view = standings.standings(id);
        assertThat(view.entries()).isEmpty();
    }

    private long publish() {
        var material = new ContestMaterial(500L, "JAVA_21", ENV, "d".repeat(64),
                2000, 5000, 256, "a".repeat(64), 10, "cHJvZ3JhbQ==",
                List.of(new ContestMaterial.Point("HIDDEN", 1, "U0VDUkVUX0lOUFVU",
                        "U0VDUkVUX09VVFBVVA==", "b".repeat(64), "c".repeat(64))));
        return contests.publishFixture(new ContestService.FixtureCommand("公开赛", "内部赛事",
                START, END, "fixture", List.of(new ContestService.FixtureProblem(1, 1000L, 500L,
                1000, 1, "私有题", "EASY", List.of(), "隐藏题面", "输入", "输出",
                2000, 5000, 256, "JAVA_21", ENV, List.of(), material))));
    }

    private static OfficialRow row(long id, long userId, long problemId, String verdict, long sec) {
        return new OfficialRow(id, userId, problemId, 500L, START.plusSeconds(sec),
                "CONTEST", "FINISHED", verdict, 1);
    }

    private static final class MutableSubmissionClient implements SubmissionServiceClient {
        private final FakeContestRepository repo;
        final List<OfficialRow> rows = new ArrayList<>();
        int activeCount;
        long resultRevision = 10;

        MutableSubmissionClient(FakeContestRepository repo) { this.repo = repo; }

        @Override public AuthoritativeSnapshot snapshot(long contestId) {
            long sum = rows.stream().mapToLong(OfficialRow::resultRevision).sum();
            return new AuthoritativeSnapshot(contestId, repo.now(), rows.size(),
                    sum + resultRevision, activeCount, List.copyOf(rows));
        }
        @Override public AcceptResult acceptContestSubmission(ContestSubmissionCommand c) {
            return new AcceptResult(1L, START, c.versionId());
        }
        @Override public long acceptContestRun(long u, long c, long p, String s, String i,
                                               String k, String e) { return 1L; }
        @Override public boolean rejudge(long c, long s, String v) { return true; }
    }

    private static final class RecordingDeliveries implements MessageDeliveryClient {
        private final List<String> items = new ArrayList<>();
        private final Set<String> seen = new HashSet<>();
        @Override public boolean deliver(String eventType, long recipientId, long contestId,
                                         long objectRevision) {
            String key = recipientId + "|" + eventType + "|" + contestId + "|" + objectRevision;
            if (seen.add(key)) items.add(key);
            return true;
        }
        List<String> items() { return List.copyOf(items); }

        List<String> ofType(String type) {
            return items.stream().filter(item -> item.contains("|" + type + "|")).toList();
        }
    }
}
