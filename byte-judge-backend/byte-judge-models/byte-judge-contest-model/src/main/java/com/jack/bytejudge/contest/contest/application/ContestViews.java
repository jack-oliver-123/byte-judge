package com.jack.bytejudge.contest.contest.application;

import com.jack.bytejudge.contest.contest.domain.AcmRanking.ProblemResult;

import java.util.List;

/** Public C-side views; every field is explicitly whitelisted to prevent private data leakage. */
public final class ContestViews {
    private ContestViews() { }

    public record ContestSummary(String contestId, String name, String description,
                                 String startAt, String endAt, String timeStatus,
                                 String publishStatus, String settlementStatus,
                                 long registrationCount, boolean registered, String actionLabel,
                                 Integer problemCount) { }

    public record MyContestItem(ContestSummary contest, String participation, Integer rank,
                                String cancellationNotice) { }

    public record Page<T>(List<T> items, long total, int pageNum, int pageSize) { }

    public record ContestProblemView(String contestId, int position, String problemId,
                                     String versionId, int problemNo, int versionNo, String title,
                                     String difficulty, List<String> tags, String statement,
                                     String inputDescription, String outputDescription,
                                     Integer timeLimitCpuMs, Integer timeLimitWallMs,
                                     Integer memoryLimitMiB, String language,
                                     List<SampleView> samples) { }

    public record SampleView(String kind, int caseOrder, String content) { }

    public record StandingEntry(int rank, String userId, String nickname, long solved, long penalty,
                                long lastAcMs, List<ProblemResult> problems) { }

    public record StandingsView(String contestId, String timeStatus, String settlementStatus,
                                long rankRevision, String settledAt, List<StandingEntry> entries) { }
}
