package com.jack.bytejudge.contest.contest.application;

import com.jack.bytejudge.contest.contest.application.port.MessageDeliveryClient;
import com.jack.bytejudge.contest.contest.domain.ContestMaterial;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException.Reason;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AT-28/31/32/40: controlled publication, private pre-start summary, registration cutoff, notices. */
class ContestServiceTest {
    private static final Instant START = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant END = Instant.parse("2026-12-01T12:00:00Z");

    private final FakeContestRepository repo = new FakeContestRepository();
    private final RecordingDeliveries deliveries = new RecordingDeliveries();
    private final NotificationOutbox outbox = new NotificationOutbox(repo, deliveries);
    private final ContestService service = new ContestService(repo, outbox);

    @Test
    void publishesPrivateContestAndNeverLeaksProblemMetadataBeforeEnd() {
        long id = service.publishFixture(fixture(START, END));
        var summary = service.detail(id, null);

        assertThat(summary.timeStatus()).isEqualTo("UPCOMING");
        assertThat(summary.actionLabel()).isEqualTo("未开赛");
        assertThat(summary.problemCount()).isNull();
        assertThat(summary.name()).isEqualTo("公开赛");
        assertThat(repo.findProblems(id)).hasSize(1);
        assertThat(repo.findProblems(id).getFirst().materialJson()).contains("U0VDUkVUX0lOUFVU");
    }

    @Test
    void registrationSucceedsUntilStartIsIdempotentAndEmitsOneNotice() {
        long id = service.publishFixture(fixture(START, END));
        var first = service.register(id, 42L);
        var retry = service.register(id, 42L);

        assertThat(retry.id()).isEqualTo(first.id());
        assertThat(repo.findRegistrations(id)).hasSize(1);
        assertThat(deliveries.items()).containsExactly("42|REGISTERED|" + id + "|1");

        repo.clock = START; // exact cutoff
        assertThatThrownBy(() -> service.register(id, 43L))
                .isInstanceOf(ContestRejectedException.class)
                .satisfies(e -> assertThat(((ContestRejectedException) e).reason())
                        .isEqualTo(Reason.REGISTRATION_CLOSED));
        assertThat(deliveries.items()).hasSize(1);
    }

    @Test
    void cancellationKeepsRegistrationAndEmitsCancelledNoticeWithoutRevivingAccess() {
        long id = service.publishFixture(fixture(START, END));
        service.register(id, 42L);

        service.cancelFixture(id, "fixture-operator");
        assertThat(service.detail(id, 42L).actionLabel()).isEqualTo("已撤销发布");
        assertThat(repo.findRegistrations(id)).hasSize(1);
        assertThat(deliveries.items()).contains("42|CANCELLED|" + id + "|2");
        assertThatThrownBy(() -> service.register(id, 44L))
                .isInstanceOf(ContestRejectedException.class)
                .satisfies(e -> assertThat(((ContestRejectedException) e).reason())
                        .isEqualTo(Reason.WITHDRAWN));
    }

    @Test
    void rescheduleEmitsDistinctRevisionNoticeToFrozenRegistrants() {
        long id = service.publishFixture(fixture(START, END));
        service.register(id, 42L);
        service.rescheduleFixture(id, START.plusSeconds(3600), END.plusSeconds(3600), "fixture");

        assertThat(deliveries.items()).contains("42|RESCHEDULED|" + id + "|2");
        assertThat(repo.findContest(id).orElseThrow().startAt()).isEqualTo(START.plusSeconds(3600));
    }

    @Test
    void recommendedAndHistoryOrderingAndFilteringFollowSpec() {
        long upcoming = service.publishFixture(fixture(START, END));
        repo.clock = Instant.parse("2026-12-01T07:00:00Z");
        long history = service.publishFixture(fixture(Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-01T09:00:00Z")));
        repo.clock = Instant.parse("2026-12-01T09:30:00Z");

        var recommended = service.listContests(null, null, null, null, null, "RECOMMENDED", 1, 20);
        assertThat(recommended.items()).extracting("contestId").containsExactly(Long.toString(upcoming));

        var historyPage = service.listContests(null, null, null, null, "ENDED", "HISTORY", 1, 20);
        assertThat(historyPage.items()).extracting("contestId").containsExactly(Long.toString(history));
        assertThat(historyPage.items().getFirst().actionLabel()).isEqualTo("竞赛练习");
    }

    @Test
    void outboxReplaysDoNotDuplicateAndTransientFailureRetries() {
        long id = service.publishFixture(fixture(START, END));
        deliveries.failNext = true;
        service.register(id, 42L);
        assertThat(deliveries.items()).isEmpty();
        assertThat(repo.outbox).hasSize(1);
        assertThat(repo.outbox.getFirst().status()).isEqualTo("PENDING");

        repo.clock = repo.clock.plusSeconds(10);
        assertThat(outbox.deliverPending()).isEqualTo(1);
        assertThat(deliveries.items()).containsExactly("42|REGISTERED|" + id + "|1");
        assertThat(outbox.deliverPending()).isEqualTo(0);
        assertThat(repo.findPendingOutbox(repo.now(), 10)).isEmpty();
    }

    private ContestService.FixtureCommand fixture(Instant start, Instant end) {
        var material = new ContestMaterial(500L, "JAVA_21", "java21-temurin-21.0.11", null,
                2000, 5000, 256, "a".repeat(64), 10, "cHJvZ3JhbQ==",
                List.of(new ContestMaterial.Point("HIDDEN", 1, "U0VDUkVUX0lOUFVU",
                        "U0VDUkVUX09VVFBVVA==", "b".repeat(64), "c".repeat(64))));
        return new ContestService.FixtureCommand("公开赛", "内部赛事", start, end, "fixture-operator",
                List.of(new ContestService.FixtureProblem(1, 1000L, 500L, 1000, 1, "私有题",
                        "EASY", List.of("dp"), "隐藏题面", "输入", "输出", 2000, 5000, 256,
                        "JAVA_21", "java21-temurin-21.0.11",
                        List.of(new ContestViews.SampleView("SAMPLE_INPUT", 1, "1")), material)));
    }

    private static final class RecordingDeliveries implements MessageDeliveryClient {
        private final List<String> items = new ArrayList<>();
        private final Set<String> seen = new HashSet<>();
        boolean failNext;

        @Override
        public boolean deliver(String eventType, long recipientId, long contestId, long objectRevision) {
            if (failNext) {
                failNext = false;
                return false;
            }
            String key = recipientId + "|" + eventType + "|" + contestId + "|" + objectRevision;
            if (seen.add(key)) {
                items.add(key);
            }
            return true;
        }

        List<String> items() { return List.copyOf(items); }
    }
}
