package com.jack.bytejudge.contest.contest.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pure personal ACM scoring and tie-breaking (BR-12). */
public final class AcmRanking {
    private static final Set<String> PENALIZED_WRONG = Set.of("WA", "TLE", "MLE", "RE", "OLE");

    private AcmRanking() { }

    public record OfficialSubmission(long submissionId, long userId, long problemId, int position,
                                     Instant acceptedAt, String effectiveVerdict) { }

    public record ProblemResult(int position, String status, long penaltyMinutes, Instant firstAcceptedAt) { }

    public record Entry(long userId, long solved, long penalty, long lastAcMs,
                        List<ProblemResult> problems, int rank) { }

    private static final Comparator<OfficialSubmission> ACCEPT_ORDER =
            Comparator.comparing(OfficialSubmission::acceptedAt).thenComparing(OfficialSubmission::submissionId);

    public static List<Entry> rank(Instant start, int problemCount, List<OfficialSubmission> submissions) {
        Map<Long, List<OfficialSubmission>> byUser = new HashMap<>();
        for (OfficialSubmission submission : submissions) {
            if (submission.effectiveVerdict() == null) {
                continue; // still judging: no effective verdict yet
            }
            byUser.computeIfAbsent(submission.userId(), ignored -> new ArrayList<>()).add(submission);
        }
        List<Entry> entries = new ArrayList<>();
        for (Map.Entry<Long, List<OfficialSubmission>> user : byUser.entrySet()) {
            long solved = 0;
            long penalty = 0;
            long lastAcMs = 0;
            Map<Integer, List<OfficialSubmission>> byProblem = new HashMap<>();
            for (OfficialSubmission submission : user.getValue()) {
                byProblem.computeIfAbsent(submission.position(), ignored -> new ArrayList<>()).add(submission);
            }
            List<ProblemResult> problems = new ArrayList<>();
            for (int position = 1; position <= problemCount; position++) {
                List<OfficialSubmission> attempts = byProblem.get(position);
                if (attempts == null || attempts.isEmpty()) {
                    problems.add(new ProblemResult(position, "UNSOLVED", 0, null));
                    continue;
                }
                attempts.sort(ACCEPT_ORDER);
                OfficialSubmission firstAc = null;
                int wrongBefore = 0;
                for (OfficialSubmission attempt : attempts) {
                    if ("AC".equals(attempt.effectiveVerdict())) {
                        if (firstAc == null) {
                            firstAc = attempt;
                        }
                        continue;
                    }
                    if (firstAc == null && PENALIZED_WRONG.contains(attempt.effectiveVerdict())) {
                        wrongBefore++;
                    }
                }
                if (firstAc == null) {
                    problems.add(new ProblemResult(position, "FAILED", 0, null));
                    continue;
                }
                long minutes = Duration.between(start, firstAc.acceptedAt()).toMinutes();
                long problemPenalty = minutes + 20L * wrongBefore;
                long acMs = Duration.between(start, firstAc.acceptedAt()).toMillis();
                solved++;
                penalty += problemPenalty;
                lastAcMs = Math.max(lastAcMs, acMs);
                problems.add(new ProblemResult(position, "SOLVED", problemPenalty, firstAc.acceptedAt()));
            }
            entries.add(new Entry(user.getKey(), solved, penalty, lastAcMs, List.copyOf(problems), 0));
        }
        entries.sort(Comparator.comparingLong(Entry::solved).reversed()
                .thenComparingLong(Entry::penalty)
                .thenComparingLong(Entry::lastAcMs)
                .thenComparingLong(Entry::userId));
        // Competition ranking: equal sort keys share a rank; userId only fixes the display order.
        List<Entry> ranked = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            Entry current = entries.get(i);
            int rank = i == 0 || !sameScore(entries.get(i - 1), current) ? i + 1 : ranked.getLast().rank();
            ranked.add(new Entry(current.userId(), current.solved(), current.penalty(),
                    current.lastAcMs(), current.problems(), rank));
        }
        return List.copyOf(ranked);
    }

    private static boolean sameScore(Entry a, Entry b) {
        return a.solved() == b.solved() && a.penalty() == b.penalty() && a.lastAcMs() == b.lastAcMs();
    }
}
