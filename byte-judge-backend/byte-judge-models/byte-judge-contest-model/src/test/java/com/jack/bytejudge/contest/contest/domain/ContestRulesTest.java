package com.jack.bytejudge.contest.contest.domain;

import com.jack.bytejudge.contest.contest.domain.ContestRules.PublishStatus;
import com.jack.bytejudge.contest.contest.domain.ContestRules.SettlementStatus;
import com.jack.bytejudge.contest.contest.domain.ContestRules.TimeStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** BR-10/11 and UX-12: server-time boundaries, registration cutoff and withdrawal semantics. */
class ContestRulesTest {
    private static final Instant START = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant END = Instant.parse("2026-12-01T12:00:00Z");

    @Test
    void timeStatusUsesHalfOpenSchedule() {
        assertThat(ContestRules.timeStatus(START.minusMillis(1), START, END)).isEqualTo(TimeStatus.UPCOMING);
        assertThat(ContestRules.timeStatus(START, START, END)).isEqualTo(TimeStatus.RUNNING);
        assertThat(ContestRules.timeStatus(END.minusMillis(1), START, END)).isEqualTo(TimeStatus.RUNNING);
        assertThat(ContestRules.timeStatus(END, START, END)).isEqualTo(TimeStatus.ENDED);
    }

    @Test
    void registrationClosesExactlyAtStartAndWithdrawalNeverAllowsRegistration() {
        assertThat(ContestRules.canRegister(PublishStatus.PUBLISHED, START.minusMillis(1), START)).isTrue();
        assertThat(ContestRules.canRegister(PublishStatus.PUBLISHED, START, START)).isFalse();
        assertThat(ContestRules.canRegister(PublishStatus.WITHDRAWN, START.minusSeconds(10), START)).isFalse();
        assertThat(ContestRules.canRegister(PublishStatus.DRAFT, START.minusSeconds(10), START)).isFalse();
    }

    @Test
    void problemsArePrivateBeforeStartEvenForRegistrantsAndOpenAfterEnd() {
        assertThat(ContestRules.canReadProblem(PublishStatus.PUBLISHED, START.minusMillis(1), START, END, true))
                .isFalse();
        assertThat(ContestRules.canReadProblem(PublishStatus.PUBLISHED, START, START, END, true)).isTrue();
        assertThat(ContestRules.canReadProblem(PublishStatus.PUBLISHED, START, START, END, false)).isFalse();
        assertThat(ContestRules.canReadProblem(PublishStatus.PUBLISHED, END, START, END, false)).isTrue();
        assertThat(ContestRules.canReadProblem(PublishStatus.WITHDRAWN, END.plusSeconds(1), START, END, true))
                .isFalse();
    }

    @Test
    void contestSubmissionRequiresRegistrationAndHalfOpenWindow() {
        assertThat(ContestRules.canContestSubmit(PublishStatus.PUBLISHED, START, START, END, true)).isTrue();
        assertThat(ContestRules.canContestSubmit(PublishStatus.PUBLISHED, END.minusMillis(1), START, END, true))
                .isTrue();
        assertThat(ContestRules.canContestSubmit(PublishStatus.PUBLISHED, END, START, END, true)).isFalse();
        assertThat(ContestRules.canContestSubmit(PublishStatus.PUBLISHED, START, START, END, false)).isFalse();
        assertThat(ContestRules.canContestSubmit(PublishStatus.WITHDRAWN, START, START, END, true)).isFalse();
    }

    @Test
    void postContestPracticeRequiresPublishedEndedContestWithoutRegistration() {
        assertThat(ContestRules.canPostContestSubmit(PublishStatus.PUBLISHED, END, END)).isTrue();
        assertThat(ContestRules.canPostContestSubmit(PublishStatus.PUBLISHED, END.minusMillis(1), END)).isFalse();
        assertThat(ContestRules.canPostContestSubmit(PublishStatus.WITHDRAWN, END.plusSeconds(1), END)).isFalse();
    }

    @Test
    void myContestActionLabelsFollowUnifiedCopy() {
        assertThat(ContestRules.actionLabel(PublishStatus.WITHDRAWN, TimeStatus.UPCOMING,
                SettlementStatus.UNSETTLED, true)).isEqualTo("已撤销发布");
        assertThat(ContestRules.actionLabel(PublishStatus.PUBLISHED, TimeStatus.UPCOMING,
                SettlementStatus.UNSETTLED, false)).isEqualTo("未开赛");
        assertThat(ContestRules.actionLabel(PublishStatus.PUBLISHED, TimeStatus.UPCOMING,
                SettlementStatus.UNSETTLED, true)).isEqualTo("已报名");
        assertThat(ContestRules.actionLabel(PublishStatus.PUBLISHED, TimeStatus.RUNNING,
                SettlementStatus.UNSETTLED, true)).isEqualTo("开始答题");
        assertThat(ContestRules.actionLabel(PublishStatus.PUBLISHED, TimeStatus.RUNNING,
                SettlementStatus.UNSETTLED, false)).isEqualTo("未报名（报名已截止）");
        assertThat(ContestRules.actionLabel(PublishStatus.PUBLISHED, TimeStatus.ENDED,
                SettlementStatus.SETTLING, true)).isEqualTo("结算中");
        assertThat(ContestRules.actionLabel(PublishStatus.PUBLISHED, TimeStatus.ENDED,
                SettlementStatus.SETTLED, true)).isEqualTo("竞赛练习");
    }
}
