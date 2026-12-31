package com.jack.bytejudge.contest.contest.application;

import com.jack.bytejudge.contest.contest.application.port.ContestRepository.ContestRow;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository.StandingRow;
import com.jack.bytejudge.contest.contest.application.ContestViews.StandingEntry;
import com.jack.bytejudge.contest.contest.application.ContestViews.StandingsView;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository;
import com.jack.bytejudge.contest.contest.application.port.SubmissionServiceClient;
import com.jack.bytejudge.contest.contest.application.port.SubmissionServiceClient.AuthoritativeSnapshot;
import com.jack.bytejudge.contest.contest.application.port.SubmissionServiceClient.OfficialRow;
import com.jack.bytejudge.contest.contest.application.port.UserDirectoryClient;
import com.jack.bytejudge.contest.contest.domain.AcmRanking;
import com.jack.bytejudge.contest.contest.domain.AcmRanking.Entry;
import com.jack.bytejudge.contest.contest.domain.AcmRanking.OfficialSubmission;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException.Reason;
import com.jack.bytejudge.contest.contest.domain.ContestRules;
import com.jack.bytejudge.contest.contest.domain.ContestRules.PublishStatus;
import com.jack.bytejudge.contest.contest.domain.ContestRules.SettlementStatus;
import com.jack.bytejudge.contest.contest.domain.ContestRules.TimeStatus;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rebuilds ACM standings from the submission service's authoritative snapshot, settles once all
 * accepted official rounds have converged, and publishes correction notices on later rejudges.
 */
public class StandingsService {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ContestRepository repository;
    private final SubmissionServiceClient submissions;
    private final UserDirectoryClient directory;
    private final NotificationOutbox outbox;

    public StandingsService(ContestRepository repository, SubmissionServiceClient submissions,
                            UserDirectoryClient directory, NotificationOutbox outbox) {
        this.repository = repository;
        this.submissions = submissions;
        this.directory = directory;
        this.outbox = outbox;
    }

    public StandingsView standings(long contestId) {
        ContestRow contest = repository.findContest(contestId)
                .orElseThrow(() -> new ContestRejectedException(Reason.NOT_FOUND, "赛事不存在或不可访问。"));
        if (contest.publishStatus() != PublishStatus.PUBLISHED) {
            throw new ContestRejectedException(Reason.NOT_FOUND, "赛事不存在或不可访问。");
        }
        Instant now = repository.now();
        TimeStatus timeStatus = ContestRules.timeStatus(now, contest.startAt(), contest.endAt());
        if (timeStatus == TimeStatus.UPCOMING) {
            throw new ContestRejectedException(Reason.PROBLEM_NOT_OPEN, "比赛尚未开始，榜单暂不可见。");
        }
        int problemCount = repository.findProblems(contestId).size();
        AuthoritativeSnapshot snapshot = submissions.snapshot(contestId);
        syncProjections(contestId, snapshot.submissions());

        List<OfficialSubmission> official = snapshot.submissions().stream()
                .filter(row -> "CONTEST".equals(row.scenario()))
                .map(row -> new OfficialSubmission(row.submissionId(), row.userId(), row.problemId(),
                        positionOf(contestId, row.problemId()), row.acceptedAt(), row.effectiveVerdict()))
                .toList();
        List<Entry> ranked = AcmRanking.rank(contest.startAt(), problemCount, official);

        Map<Long, StandingRow> previous = new HashMap<>();
        for (StandingRow row : repository.findStandings(contestId)) {
            previous.put(row.userId(), row);
        }
        List<StandingRow> next = new ArrayList<>();
        Set<Long> affected = new HashSet<>();
        long rankRevision = contest.rankRevision();
        for (Entry entry : ranked) {
            String perProblem = JSON.writeValueAsString(entry.problems());
            StandingRow old = previous.get(entry.userId());
            if (old == null || old.solved() != entry.solved() || old.penalty() != entry.penalty()
                    || old.lastAcMs() != entry.lastAcMs() || !old.perProblemJson().equals(perProblem)) {
                affected.add(entry.userId());
            }
            next.add(new StandingRow(old == null ? repository.nextId() : old.id(), contestId,
                    entry.userId(), (int) entry.solved(), entry.penalty(), entry.lastAcMs(),
                    perProblem, rankRevision + 1, now));
        }
        for (Long missing : previous.keySet()) {
            if (!ranked.stream().anyMatch(e -> e.userId() == missing)) {
                affected.add(missing);
            }
        }
        boolean rankingChanged = !affected.isEmpty();
        long nextRankRevision = rankRevision + (rankingChanged ? 1 : 0);
        for (int i = 0; i < next.size(); i++) {
            StandingRow row = next.get(i);
            next.set(i, new StandingRow(row.id(), contestId, row.userId(), row.solved(),
                    row.penalty(), row.lastAcMs(), row.perProblemJson(), nextRankRevision, now));
        }
        repository.replaceStandings(contestId, next, nextRankRevision, now);

        SettlementStatus settlement = contest.settlementStatus();
        long settlementRevision = contest.settlementRevision();
        long settledResultRevision = contest.settledResultRevision();
        Instant settledAt = contest.settledAt();
        if (timeStatus == TimeStatus.RUNNING) {
            settlement = SettlementStatus.UNSETTLED;
        } else if (snapshot.activeCount() > 0) {
            settlement = SettlementStatus.SETTLING;
        } else {
            if (settledAt == null) {
                settlement = SettlementStatus.SETTLED;
                settledResultRevision = snapshot.resultRevision();
                settledAt = now;
                for (var registration : repository.findRegistrations(contestId)) {
                    outbox.enqueue("SETTLED", registration.userId(), contestId, settlementRevision);
                }
            } else if (snapshot.resultRevision() != settledResultRevision) {
                // A late authoritative verdict or a rejudge after settlement changes the official board.
                settlementRevision++;
                settlement = SettlementStatus.SETTLED;
                settledResultRevision = snapshot.resultRevision();
                settledAt = now;
                for (Long userId : affected) {
                    outbox.enqueue("REJUDGED", userId, contestId, settlementRevision);
                }
            } else {
                settlement = SettlementStatus.SETTLED;
            }
        }
        repository.updateSettlement(contestId, settlement, settlementRevision,
                settledResultRevision, nextRankRevision, settledAt, now);
        outbox.deliverPending();

        Map<Long, String> names = directory.displayNames(ranked.stream().map(Entry::userId).toList());
        List<StandingEntry> entries = ranked.stream()
                .map(entry -> new StandingEntry(entry.rank(), Long.toString(entry.userId()),
                        names.get(entry.userId()), entry.solved(), entry.penalty(),
                        entry.lastAcMs(), entry.problems()))
                .toList();
        return new StandingsView(Long.toString(contestId), timeStatus.name(), settlement.name(),
                nextRankRevision, settledAt == null ? null : settledAt.toString(), entries);
    }

    /** Controlled rejudge entry point; updates authoritative verdict and lets standings correct. */
    public void rejudge(long contestId, long submissionId, String verdict) {
        repository.findContest(contestId)
                .orElseThrow(() -> new ContestRejectedException(Reason.NOT_FOUND, "赛事不存在或不可访问。"));
        if (!submissions.rejudge(contestId, submissionId, verdict)) {
            throw new ContestRejectedException(Reason.RESULT_UNAVAILABLE,
                    "重判目标不存在、未终态或不属于该赛事正式提交。");
        }
        standings(contestId);
    }

    private void syncProjections(long contestId, List<OfficialRow> rows) {
        Map<Long, com.jack.bytejudge.contest.contest.application.port.ContestRepository.ProjectionRow> existing =
                new HashMap<>();
        for (var row : repository.findProjections(contestId)) {
            existing.put(row.submissionId(), row);
        }
        for (OfficialRow row : rows) {
            if (!"CONTEST".equals(row.scenario())) {
                continue; // RUN and POST_CONTEST never enter the official projection
            }
            var old = existing.get(row.submissionId());
            if (old != null && old.resultRevision() >= row.resultRevision()) {
                continue;
            }
            repository.upsertProjection(new com.jack.bytejudge.contest.contest.application.port.ContestRepository.ProjectionRow(
                    old == null ? repository.nextId() : old.id(), contestId, row.submissionId(),
                    row.userId(), row.problemId(), positionOf(contestId, row.problemId()),
                    row.acceptedAt(), row.status(), row.effectiveVerdict(), row.versionId(),
                    row.resultRevision(), repository.now()));
        }
    }

    private int positionOf(long contestId, long problemId) {
        return repository.findProblems(contestId).stream()
                .filter(p -> p.problemId() == problemId)
                .map(p -> p.position())
                .findFirst().orElse(0);
    }
}
