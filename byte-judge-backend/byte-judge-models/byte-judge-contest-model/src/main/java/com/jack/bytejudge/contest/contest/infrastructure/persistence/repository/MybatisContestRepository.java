package com.jack.bytejudge.contest.contest.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository;
import com.jack.bytejudge.contest.contest.domain.ContestRules.PublishStatus;
import com.jack.bytejudge.contest.contest.domain.ContestRules.SettlementStatus;
import com.jack.bytejudge.contest.contest.infrastructure.persistence.mapper.ContestMapper;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** MyBatis adapter for contest-owned tables. */
public final class MybatisContestRepository implements ContestRepository {
    private final ContestMapper mapper;
    private final IdentifierGenerator identifiers;

    public MybatisContestRepository(ContestMapper mapper, IdentifierGenerator identifiers) {
        this.mapper = mapper;
        this.identifiers = identifiers;
    }

    @Override
    public Instant now() {
        return mapper.now();
    }

    @Override
    public long nextId() {
        return identifiers.nextId(new Object()).longValue();
    }

    @Override
    public Optional<ContestRow> findContest(long contestId) {
        return Optional.ofNullable(mapper.findContest(contestId));
    }

    @Override
    public List<ContestRow> findPublishedContests() {
        return mapper.findPublishedContests();
    }

    @Override
    public List<ContestProblemRow> findProblems(long contestId) {
        return mapper.findProblems(contestId);
    }

    @Override
    public Optional<ContestProblemRow> findProblem(long contestId, int position) {
        return Optional.ofNullable(mapper.findProblem(contestId, position));
    }

    @Override
    public void insertContest(ContestRow contest) {
        mapper.insertContest(contest);
    }

    @Override
    public void insertProblems(List<ContestProblemRow> problems) {
        if (!problems.isEmpty()) {
            mapper.insertProblems(problems);
        }
    }

    @Override
    public void updateSchedule(long contestId, Instant startAt, Instant endAt,
                               long configRevision, Instant now) {
        mapper.updateSchedule(contestId, startAt, endAt, configRevision, now);
    }

    @Override
    public void updatePublishStatus(long contestId, PublishStatus status, long configRevision,
                                    Instant now) {
        mapper.updatePublishStatus(contestId, status.name(), configRevision, now);
    }

    @Override
    public Optional<RegistrationRow> findRegistration(long contestId, long userId) {
        return Optional.ofNullable(mapper.findRegistration(contestId, userId));
    }

    @Override
    public List<RegistrationRow> findRegistrations(long contestId) {
        return mapper.findRegistrations(contestId);
    }

    @Override
    public List<RegistrationRow> findRegistrationsOfUser(long userId) {
        return mapper.findRegistrationsOfUser(userId);
    }

    @Override
    public void insertRegistration(RegistrationRow registration) {
        mapper.insertRegistration(registration);
    }

    @Override
    public void incrementRegistrationCount(long contestId) {
        mapper.incrementRegistrationCount(contestId);
    }

    @Override
    public void insertOutbox(OutboxRow row) {
        mapper.insertOutbox(row);
    }

    @Override
    public List<OutboxRow> findPendingOutbox(Instant now, int limit) {
        return mapper.findPendingOutbox(now, limit);
    }

    @Override
    public void markOutboxSent(long id, Instant now) {
        mapper.markOutboxSent(id, now);
    }

    @Override
    public void markOutboxFailed(long id, String error, Instant nextAttemptAt) {
        mapper.markOutboxFailed(id, "PENDING", error, nextAttemptAt);
    }

    @Override
    public void upsertProjection(ProjectionRow row) {
        mapper.upsertProjection(row);
    }

    @Override
    public List<ProjectionRow> findProjections(long contestId) {
        return mapper.findProjections(contestId);
    }

    @Override
    @Transactional
    public void replaceStandings(long contestId, List<StandingRow> rows, long revision, Instant now) {
        mapper.clearStandings(contestId);
        if (!rows.isEmpty()) {
            mapper.insertStandings(rows);
        }
    }

    @Override
    public List<StandingRow> findStandings(long contestId) {
        return mapper.findStandings(contestId);
    }

    @Override
    public List<StandingRow> findStandingsOfUser(long userId) {
        return mapper.findStandingsOfUser(userId);
    }

    @Override
    public void updateSettlement(long contestId, SettlementStatus status, long settlementRevision,
                                 long settledResultRevision, long rankRevision,
                                 Instant settledAt, Instant now) {
        mapper.updateSettlement(contestId, status.name(), settlementRevision,
                settledResultRevision, rankRevision, settledAt, now);
    }

    @Override
    public void insertFixtureAudit(long contestId, String action, String actor, Instant now) {
        mapper.insertFixtureAudit(nextId(), contestId, action, actor, now);
    }
}
