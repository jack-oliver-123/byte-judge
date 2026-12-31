package com.jack.bytejudge.contest.contest.application;

import com.jack.bytejudge.contest.contest.application.port.ContestRepository;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException.Reason;
import com.jack.bytejudge.contest.contest.domain.ContestRules.PublishStatus;
import com.jack.bytejudge.contest.contest.domain.ContestRules.SettlementStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** In-memory persistence for non-container application tests; mirrors the DB unique constraints. */
final class FakeContestRepository implements ContestRepository {
    Instant clock = Instant.parse("2026-12-01T09:00:00Z");
    long sequence = 1000L;
    final Map<Long, ContestRow> contests = new HashMap<>();
    final Map<Long, List<ContestProblemRow>> problems = new HashMap<>();
    final List<RegistrationRow> registrations = new ArrayList<>();
    final List<OutboxRow> outbox = new ArrayList<>();
    final Map<Long, Map<Long, ProjectionRow>> projections = new HashMap<>();
    final Map<Long, List<StandingRow>> standings = new HashMap<>();

    @Override public Instant now() { return clock; }
    @Override public long nextId() { return sequence++; }
    @Override public Optional<ContestRow> findContest(long id) { return Optional.ofNullable(contests.get(id)); }
    @Override public List<ContestRow> findPublishedContests() {
        return contests.values().stream().filter(c -> c.publishStatus() == PublishStatus.PUBLISHED).toList();
    }
    @Override public List<ContestProblemRow> findProblems(long contestId) {
        return problems.getOrDefault(contestId, List.of()).stream()
                .sorted(Comparator.comparingInt(ContestProblemRow::position)).toList();
    }
    @Override public Optional<ContestProblemRow> findProblem(long contestId, int position) {
        return findProblems(contestId).stream().filter(p -> p.position() == position).findFirst();
    }
    @Override public void insertContest(ContestRow contest) { contests.put(contest.id(), contest); }
    @Override public void insertProblems(List<ContestProblemRow> rows) {
        for (ContestProblemRow row : rows) {
            problems.computeIfAbsent(row.contestId(), ignored -> new ArrayList<>()).add(row);
        }
    }
    @Override public void updateSchedule(long contestId, Instant startAt, Instant endAt,
                                         long configRevision, Instant now) {
        ContestRow old = require(contestId);
        contests.put(contestId, new ContestRow(old.id(), old.name(), old.description(), startAt, endAt,
                old.publishStatus(), configRevision, old.registrationCount(), old.settlementStatus(),
                old.settlementRevision(), old.settledResultRevision(), old.rankRevision(),
                old.settledAt(), old.createdAt(), now));
    }
    @Override public void updatePublishStatus(long contestId, PublishStatus status,
                                              long configRevision, Instant now) {
        ContestRow old = require(contestId);
        contests.put(contestId, new ContestRow(old.id(), old.name(), old.description(),
                old.startAt(), old.endAt(), status, configRevision, old.registrationCount(),
                old.settlementStatus(), old.settlementRevision(), old.settledResultRevision(),
                old.rankRevision(), old.settledAt(), old.createdAt(), now));
    }
    @Override public Optional<RegistrationRow> findRegistration(long contestId, long userId) {
        return registrations.stream().filter(r -> r.contestId() == contestId && r.userId() == userId)
                .findFirst();
    }
    @Override public List<RegistrationRow> findRegistrations(long contestId) {
        return registrations.stream().filter(r -> r.contestId() == contestId).toList();
    }
    @Override public List<RegistrationRow> findRegistrationsOfUser(long userId) {
        return registrations.stream().filter(r -> r.userId() == userId).toList();
    }
    @Override public void insertRegistration(RegistrationRow registration) {
        if (findRegistration(registration.contestId(), registration.userId()).isPresent()) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "duplicate registration");
        }
        registrations.add(registration);
    }
    @Override public void incrementRegistrationCount(long contestId) {
        ContestRow old = require(contestId);
        contests.put(contestId, new ContestRow(old.id(), old.name(), old.description(),
                old.startAt(), old.endAt(), old.publishStatus(), old.configRevision(),
                old.registrationCount() + 1, old.settlementStatus(), old.settlementRevision(),
                old.settledResultRevision(), old.rankRevision(), old.settledAt(),
                old.createdAt(), old.updatedAt()));
    }
    @Override public void insertOutbox(OutboxRow row) {
        if (outbox.stream().anyMatch(r -> r.eventType().equals(row.eventType())
                && r.recipientId() == row.recipientId() && r.contestId() == row.contestId()
                && r.objectRevision() == row.objectRevision())) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "duplicate outbox key");
        }
        outbox.add(row);
    }
    @Override public List<OutboxRow> findPendingOutbox(Instant now, int limit) {
        return outbox.stream().filter(r -> "PENDING".equals(r.status())
                        && !r.nextAttemptAt().isAfter(now)).limit(limit).toList();
    }
    @Override public void markOutboxSent(long id, Instant now) {
        replaceOutbox(id, r -> new OutboxRow(r.id(), r.eventType(), r.recipientId(), r.contestId(),
                r.objectRevision(), "SENT", r.attempts() + 1, r.nextAttemptAt(), r.createdAt(),
                now, null));
    }
    @Override public void markOutboxFailed(long id, String error, Instant nextAttemptAt) {
        replaceOutbox(id, r -> new OutboxRow(r.id(), r.eventType(), r.recipientId(), r.contestId(),
                r.objectRevision(), "PENDING", r.attempts() + 1, nextAttemptAt, r.createdAt(),
                r.sentAt(), error));
    }
    @Override public void upsertProjection(ProjectionRow row) {
        projections.computeIfAbsent(row.contestId(), ignored -> new HashMap<>())
                .put(row.submissionId(), row);
    }
    @Override public List<ProjectionRow> findProjections(long contestId) {
        return List.copyOf(projections.getOrDefault(contestId, Map.of()).values());
    }
    @Override public void replaceStandings(long contestId, List<StandingRow> rows, long revision,
                                           Instant now) {
        standings.put(contestId, new ArrayList<>(rows));
    }
    @Override public List<StandingRow> findStandings(long contestId) {
        return standings.getOrDefault(contestId, List.of());
    }
    @Override public List<StandingRow> findStandingsOfUser(long userId) {
        return standings.values().stream().flatMap(List::stream)
                .filter(s -> s.userId() == userId).toList();
    }
    @Override public void updateSettlement(long contestId, SettlementStatus status,
                                           long settlementRevision, long settledResultRevision,
                                           long rankRevision, Instant settledAt, Instant now) {
        ContestRow old = require(contestId);
        contests.put(contestId, new ContestRow(old.id(), old.name(), old.description(),
                old.startAt(), old.endAt(), old.publishStatus(), old.configRevision(),
                old.registrationCount(), status, settlementRevision, settledResultRevision,
                rankRevision, settledAt, old.createdAt(), now));
    }
    @Override public void insertFixtureAudit(long contestId, String action, String actor, Instant now) { }

    private ContestRow require(long id) {
        return contests.get(id);
    }

    private void replaceOutbox(long id, java.util.function.UnaryOperator<OutboxRow> update) {
        for (int i = 0; i < outbox.size(); i++) {
            if (outbox.get(i).id() == id) {
                outbox.set(i, update.apply(outbox.get(i)));
                return;
            }
        }
    }
}
