package com.jack.bytejudge.contest.contest.domain;

import java.time.Instant;

/** Pure server-time state rules for FR-20/21/22 and BR-10/11. */
public final class ContestRules {
    private ContestRules() { }

    public enum PublishStatus { DRAFT, PUBLISHED, WITHDRAWN, DELETED }
    public enum TimeStatus { UPCOMING, RUNNING, ENDED }
    public enum SettlementStatus { UNSETTLED, SETTLING, SETTLED, CORRECTING }

    public static TimeStatus timeStatus(Instant now, Instant start, Instant end) {
        if (now.isBefore(start)) {
            return TimeStatus.UPCOMING;
        }
        return now.isBefore(end) ? TimeStatus.RUNNING : TimeStatus.ENDED;
    }

    public static boolean canRegister(PublishStatus publishStatus, Instant now, Instant start) {
        return publishStatus == PublishStatus.PUBLISHED && now.isBefore(start);
    }

    public static boolean canReadProblem(PublishStatus publishStatus, Instant now, Instant start,
                                         Instant end, boolean registered) {
        if (publishStatus != PublishStatus.PUBLISHED) {
            return false;
        }
        if (!now.isBefore(end)) {
            return true; // ended published contest: guests may read the frozen statement
        }
        return registered && !now.isBefore(start);
    }

    public static boolean canContestSubmit(PublishStatus publishStatus, Instant acceptedAt,
                                           Instant start, Instant end, boolean registered) {
        return publishStatus == PublishStatus.PUBLISHED && registered
                && !acceptedAt.isBefore(start) && acceptedAt.isBefore(end);
    }

    public static boolean canPostContestSubmit(PublishStatus publishStatus, Instant now, Instant end) {
        return publishStatus == PublishStatus.PUBLISHED && !now.isBefore(end);
    }

    /** Unified C-side copy for FR-18/20 and UX-12. */
    public static String actionLabel(PublishStatus publishStatus, TimeStatus timeStatus,
                                     SettlementStatus settlementStatus, boolean registered) {
        if (publishStatus == PublishStatus.WITHDRAWN) {
            return "已撤销发布";
        }
        return switch (timeStatus) {
            case UPCOMING -> registered ? "已报名" : "未开赛";
            case RUNNING -> registered ? "开始答题" : "未报名（报名已截止）";
            case ENDED -> settlementStatus == SettlementStatus.SETTLING
                    || settlementStatus == SettlementStatus.CORRECTING ? "结算中" : "竞赛练习";
        };
    }
}
