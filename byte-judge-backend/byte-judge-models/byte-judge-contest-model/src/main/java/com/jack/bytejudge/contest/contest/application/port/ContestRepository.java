package com.jack.bytejudge.contest.contest.application.port;

import com.jack.bytejudge.contest.contest.domain.ContestRules.PublishStatus;
import com.jack.bytejudge.contest.contest.domain.ContestRules.SettlementStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence port owned by the contest service; implementations never cross service boundaries. */
public interface ContestRepository {

    Instant now();

    long nextId();

    Optional<ContestRow> findContest(long contestId);

    List<ContestRow> findPublishedContests();

    List<ContestProblemRow> findProblems(long contestId);

    Optional<ContestProblemRow> findProblem(long contestId, int position);

    void insertContest(ContestRow contest);

    void insertProblems(List<ContestProblemRow> problems);

    void updateSchedule(long contestId, Instant startAt, Instant endAt, long configRevision, Instant now);

    void updatePublishStatus(long contestId, PublishStatus status, long configRevision, Instant now);

    Optional<RegistrationRow> findRegistration(long contestId, long userId);

    List<RegistrationRow> findRegistrations(long contestId);

    List<RegistrationRow> findRegistrationsOfUser(long userId);

    void insertRegistration(RegistrationRow registration);

    void incrementRegistrationCount(long contestId);

    void insertOutbox(OutboxRow row);

    List<OutboxRow> findPendingOutbox(Instant now, int limit);

    void markOutboxSent(long id, Instant now);

    void markOutboxFailed(long id, String error, Instant nextAttemptAt);

    void upsertProjection(ProjectionRow row);

    List<ProjectionRow> findProjections(long contestId);

    void replaceStandings(long contestId, List<StandingRow> rows, long revision, Instant now);

    List<StandingRow> findStandings(long contestId);

    List<StandingRow> findStandingsOfUser(long userId);

    void updateSettlement(long contestId, SettlementStatus status, long settlementRevision,
                          long settledResultRevision, long rankRevision, Instant settledAt, Instant now);

    void insertFixtureAudit(long contestId, String action, String actor, Instant now);

    record ContestRow(long id, String name, String description, Instant startAt, Instant endAt,
                      PublishStatus publishStatus, long configRevision, long registrationCount,
                      SettlementStatus settlementStatus, long settlementRevision,
                      long settledResultRevision, long rankRevision,
                      Instant settledAt, Instant createdAt, Instant updatedAt) { }

    record ContestProblemRow(long id, long contestId, int position, long problemId, long versionId,
                             int problemNo, int versionNo, String title, String difficulty,
                             String tagsJson, String statement, String inputDescription,
                             String outputDescription, Integer timeLimitCpuMs, Integer timeLimitWallMs,
                             Integer memoryLimitMiB, String language, String environmentId,
                             String samplesJson, String materialJson, String contentDigest) { }

    record RegistrationRow(long id, long contestId, long userId, long revision, String status,
                           Instant createdAt) { }

    record OutboxRow(long id, String eventType, long recipientId, long contestId, long objectRevision,
                     String status, int attempts, Instant nextAttemptAt, Instant createdAt,
                     Instant sentAt, String lastError) { }

    record ProjectionRow(long id, long contestId, long submissionId, long userId, long problemId,
                         int position, Instant acceptedAt, String status, String effectiveVerdict,
                         long verifiedVersionId, long resultRevision, Instant updatedAt) { }

    record StandingRow(long id, long contestId, long userId, int solved, long penalty, long lastAcMs,
                       String perProblemJson, long revision, Instant updatedAt) { }
}
