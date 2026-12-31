package com.jack.bytejudge.contest.contest.application;

import com.jack.bytejudge.contest.contest.application.port.MessageDeliveryClient;
import com.jack.bytejudge.contest.contest.application.port.SubmissionServiceClient;
import com.jack.bytejudge.contest.contest.domain.ContestMaterial;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException.Reason;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AT-33/35/40: frozen versions, pre-start confidentiality, unregistered isolation and scenario split. */
class ContestPlayServiceTest {
    private static final Instant START = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant END = Instant.parse("2026-12-01T12:00:00Z");
    private static final String ENV = "java21-temurin-21.0.11";

    private final FakeContestRepository repo = new FakeContestRepository();
    private final RecordingSubmissionClient client = new RecordingSubmissionClient();
    private final ContestService contests = new ContestService(repo,
            new NotificationOutbox(repo, new MessageDeliveryClient() {
                @Override public boolean deliver(String e, long r, long c, long v) { return true; }
            }));
    private final ContestPlayService play = new ContestPlayService(repo, client);

    @Test
    void preStartStatementIsHiddenEvenForRegistrantAndPublicViewsCarryNoHiddenData() {
        long id = publish();
        contests.register(id, 42L);

        assertThatThrownBy(() -> play.problems(id, 42L))
                .isInstanceOf(ContestRejectedException.class)
                .satisfies(e -> assertThat(((ContestRejectedException) e).reason())
                        .isEqualTo(Reason.PROBLEM_NOT_OPEN))
                .hasMessageContaining("比赛尚未开始");
        assertThatThrownBy(() -> play.run(id, 42L, 1, "code", "input", "r1"))
                .isInstanceOf(ContestRejectedException.class)
                .satisfies(e -> assertThat(((ContestRejectedException) e).reason())
                        .isEqualTo(Reason.PROBLEM_NOT_OPEN));

        repo.clock = START;
        var views = play.problems(id, 42L);
        assertThat(views).hasSize(1);
        assertThat(views.getFirst().statement()).isEqualTo("隐藏题面");
        String json = tools.jackson.databind.json.JsonMapper.builder().build()
                .writeValueAsString(views);
        assertThat(json).doesNotContain("SECRET_INPUT", "materialJson", "contentDigest", "environmentId");
    }

    @Test
    void unregisteredUserCannotReadProblemsOrSubmitDuringContest() {
        long id = publish();
        repo.clock = START;

        assertThatThrownBy(() -> play.problems(id, 99L))
                .isInstanceOf(ContestRejectedException.class)
                .satisfies(e -> assertThat(((ContestRejectedException) e).reason())
                        .isEqualTo(Reason.PROBLEM_NOT_OPEN))
                .hasMessageContaining("仅已报名选手");
        assertThatThrownBy(() -> play.submit(id, 99L, 1, 1000L, 500L, "JAVA_21", ENV,
                "code", "key-1", "CONTEST"))
                .isInstanceOf(ContestRejectedException.class)
                .satisfies(e -> assertThat(((ContestRejectedException) e).reason())
                        .isEqualTo(Reason.NOT_REGISTERED));
        assertThat(client.commands).isEmpty();
    }

    @Test
    void frozenVersionAndEnvironmentAreEnforcedAndScenarioIsTrusted() {
        long id = publish();
        contests.register(id, 42L);
        repo.clock = START;

        assertThatThrownBy(() -> play.submit(id, 42L, 1, 1000L, 999L, "JAVA_21", ENV,
                "code", "key-bad", "CONTEST"))
                .isInstanceOf(ContestRejectedException.class)
                .satisfies(e -> assertThat(((ContestRejectedException) e).reason())
                        .isEqualTo(Reason.VERSION_CONFLICT));
        assertThatThrownBy(() -> play.submit(id, 42L, 1, 1000L, 500L, "JAVA_21", ENV,
                "code", "key-bad", "PRACTICE"))
                .isInstanceOf(ContestRejectedException.class)
                .satisfies(e -> assertThat(((ContestRejectedException) e).reason())
                        .isEqualTo(Reason.INVALID_SUBMISSION));

        play.submit(id, 42L, 1, 1000L, 500L, "JAVA_21", ENV, "code", "key-ok", "CONTEST");
        assertThat(client.commands).hasSize(1);
        assertThat(client.commands.getFirst().scenario()).isEqualTo("CONTEST");
        assertThat(client.commands.getFirst().versionId()).isEqualTo(500L);
        assertThat(client.commands.getFirst().contestId()).isEqualTo(id);
    }

    @Test
    void afterEndGuestCanReadStatementAndUnregisteredUserCanPostContestPractice() {
        long id = publish();
        contests.register(id, 42L);
        repo.clock = END;

        assertThat(play.problems(id, null)).hasSize(1);
        assertThatThrownBy(() -> play.submit(id, 99L, 1, 1000L, 500L, "JAVA_21", ENV,
                "code", "key-c", "CONTEST"))
                .isInstanceOf(ContestRejectedException.class)
                .satisfies(e -> assertThat(((ContestRejectedException) e).reason())
                        .isEqualTo(Reason.REGISTRATION_CLOSED));
        play.submit(id, 99L, 1, 1000L, 500L, "JAVA_21", ENV, "code", "key-p", "POST_CONTEST");
        assertThat(client.commands).containsExactly(new SubmissionServiceClient.ContestSubmissionCommand(
                id, 99L, 1000L, 500L, 1, "JAVA_21", ENV, "code", "key-p", "POST_CONTEST", START, END));
    }

    private long publish() {
        var material = new ContestMaterial(500L, "JAVA_21", ENV, "d".repeat(64),
                2000, 5000, 256, "a".repeat(64), 10, "cHJvZ3JhbQ==",
                List.of(new ContestMaterial.Point("HIDDEN", 1, "U0VDUkVUX0lOUFVU",
                        "U0VDUkVUX09VVFBVVA==", "b".repeat(64), "c".repeat(64))));
        return contests.publishFixture(new ContestService.FixtureCommand("公开赛", "内部赛事",
                START, END, "fixture", List.of(new ContestService.FixtureProblem(1, 1000L, 500L,
                1000, 1, "私有题", "EASY", List.of("dp"), "隐藏题面", "输入", "输出",
                2000, 5000, 256, "JAVA_21", ENV, List.of(), material))));
    }

    private static final class RecordingSubmissionClient implements SubmissionServiceClient {
        final List<ContestSubmissionCommand> commands = new java.util.ArrayList<>();

        @Override public AcceptResult acceptContestSubmission(ContestSubmissionCommand command) {
            commands.add(command);
            return new AcceptResult(700L, Instant.parse("2026-12-01T10:01:00Z"), command.versionId());
        }
        @Override public long acceptContestRun(long u, long c, long p, String s, String i,
                                               String k, String e) { return 800L; }
        @Override public AuthoritativeSnapshot snapshot(long contestId) {
            return new AuthoritativeSnapshot(contestId, Instant.now(), 0, 0, 0, List.of());
        }
        @Override public boolean rejudge(long c, long s, String v) { return false; }
    }
}
