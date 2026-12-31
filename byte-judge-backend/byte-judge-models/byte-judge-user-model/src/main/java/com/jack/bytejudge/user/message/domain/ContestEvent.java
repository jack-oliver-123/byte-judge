package com.jack.bytejudge.user.message.domain;

public enum ContestEvent {
    REGISTERED("报名成功", "你已成功报名，请留意比赛时间。"),
    RESCHEDULED("竞赛改期", "你报名的竞赛已改期，请查看最新赛程。"),
    CANCELLED("竞赛撤销发布", "本次竞赛已撤销发布，报名记录仍然保留。"),
    SETTLED("竞赛已结算", "本次竞赛已完成结算，可以查看最终排名。"),
    REJUDGED("竞赛成绩更正", "重判已更正正式成绩，请查看最新结果。");

    private final String title;
    private final String summary;

    ContestEvent(String title, String summary) {
        this.title = title;
        this.summary = summary;
    }

    public String title() {
        return title;
    }

    public String summary() {
        return summary;
    }

    public String targetPath(long contestId) {
        return this == CANCELLED ? null : "/contests/" + contestId;
    }
}
