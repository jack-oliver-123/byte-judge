package com.jack.bytejudge.contest.contest.infrastructure.persistence.mapper;

import com.jack.bytejudge.contest.contest.application.port.ContestRepository.ContestProblemRow;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository.ContestRow;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository.OutboxRow;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository.ProjectionRow;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository.RegistrationRow;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository.StandingRow;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/** Contest-owned SQL. Frozen problem snapshots have no UPDATE or DELETE statement by design. */
@Mapper
public interface ContestMapper {

    @Select("SELECT UTC_TIMESTAMP(3)")
    Instant now();

    @Select("""
            SELECT id, name, description, startAt, endAt, publishStatus, configRevision,
                   registrationCount, settlementStatus, settlementRevision, settledResultRevision,
                   rankRevision, settledAt, createdAt, updatedAt
            FROM contest WHERE id = #{id}
            """)
    ContestRow findContest(@Param("id") long id);

    @Select("""
            SELECT id, name, description, startAt, endAt, publishStatus, configRevision,
                   registrationCount, settlementStatus, settlementRevision, settledResultRevision,
                   rankRevision, settledAt, createdAt, updatedAt
            FROM contest WHERE publishStatus = 'PUBLISHED'
            """)
    List<ContestRow> findPublishedContests();

    @Insert("""
            INSERT INTO contest (id, name, description, startAt, endAt, publishStatus, configRevision,
                registrationCount, settlementStatus, settlementRevision, settledResultRevision,
                rankRevision, settledAt, createdAt, updatedAt)
            VALUES (#{c.id}, #{c.name}, #{c.description}, #{c.startAt}, #{c.endAt},
                #{c.publishStatus}, #{c.configRevision}, #{c.registrationCount},
                #{c.settlementStatus}, #{c.settlementRevision}, #{c.settledResultRevision},
                #{c.rankRevision}, #{c.settledAt}, #{c.createdAt}, #{c.updatedAt})
            """)
    int insertContest(@Param("c") ContestRow contest);

    @Insert("""
            <script>
            INSERT INTO contest_problem (id, contestId, position, problemId, versionId, problemNo,
                versionNo, title, difficulty, tagsJson, statement, inputDescription,
                outputDescription, timeLimitCpuMs, timeLimitWallMs, memoryLimitMiB, language,
                environmentId, samplesJson, materialJson, contentDigest, createdAt)
            VALUES
            <foreach collection="rows" item="p" separator=",">
                (#{p.id}, #{p.contestId}, #{p.position}, #{p.problemId}, #{p.versionId},
                 #{p.problemNo}, #{p.versionNo}, #{p.title}, #{p.difficulty}, #{p.tagsJson},
                 #{p.statement}, #{p.inputDescription}, #{p.outputDescription},
                 #{p.timeLimitCpuMs}, #{p.timeLimitWallMs}, #{p.memoryLimitMiB}, #{p.language},
                 #{p.environmentId}, #{p.samplesJson}, #{p.materialJson}, #{p.contentDigest}, UTC_TIMESTAMP(3))
            </foreach>
            </script>
            """)
    int insertProblems(@Param("rows") List<ContestProblemRow> rows);

    @Select("""
            SELECT id, contestId, position, problemId, versionId, problemNo, versionNo, title,
                   difficulty, tagsJson, statement, inputDescription, outputDescription,
                   timeLimitCpuMs, timeLimitWallMs, memoryLimitMiB, language, environmentId,
                   samplesJson, materialJson, contentDigest
            FROM contest_problem WHERE contestId = #{contestId} ORDER BY position ASC
            """)
    List<ContestProblemRow> findProblems(@Param("contestId") long contestId);

    @Select("""
            SELECT id, contestId, position, problemId, versionId, problemNo, versionNo, title,
                   difficulty, tagsJson, statement, inputDescription, outputDescription,
                   timeLimitCpuMs, timeLimitWallMs, memoryLimitMiB, language, environmentId,
                   samplesJson, materialJson, contentDigest
            FROM contest_problem WHERE contestId = #{contestId} AND position = #{position}
            """)
    ContestProblemRow findProblem(@Param("contestId") long contestId, @Param("position") int position);

    @Update("""
            UPDATE contest SET startAt = #{startAt}, endAt = #{endAt},
                configRevision = #{configRevision}, updatedAt = #{now}
            WHERE id = #{contestId} AND configRevision < #{configRevision}
            """)
    int updateSchedule(@Param("contestId") long contestId, @Param("startAt") Instant startAt,
                       @Param("endAt") Instant endAt, @Param("configRevision") long configRevision,
                       @Param("now") Instant now);

    @Update("""
            UPDATE contest SET publishStatus = #{status}, configRevision = #{configRevision},
                updatedAt = #{now}
            WHERE id = #{contestId} AND configRevision < #{configRevision}
            """)
    int updatePublishStatus(@Param("contestId") long contestId, @Param("status") String status,
                            @Param("configRevision") long configRevision, @Param("now") Instant now);

    @Select("""
            SELECT id, contestId, userId, revision, status, createdAt
            FROM registration WHERE contestId = #{contestId} AND userId = #{userId}
            """)
    RegistrationRow findRegistration(@Param("contestId") long contestId, @Param("userId") long userId);

    @Select("""
            SELECT id, contestId, userId, revision, status, createdAt
            FROM registration WHERE contestId = #{contestId} ORDER BY id ASC
            """)
    List<RegistrationRow> findRegistrations(@Param("contestId") long contestId);

    @Select("""
            SELECT id, contestId, userId, revision, status, createdAt
            FROM registration WHERE userId = #{userId} ORDER BY id ASC
            """)
    List<RegistrationRow> findRegistrationsOfUser(@Param("userId") long userId);

    @Insert("""
            INSERT INTO registration (id, contestId, userId, revision, status, createdAt)
            VALUES (#{r.id}, #{r.contestId}, #{r.userId}, #{r.revision}, #{r.status}, #{r.createdAt})
            """)
    int insertRegistration(@Param("r") RegistrationRow registration);

    @Update("UPDATE contest SET registrationCount = registrationCount + 1 WHERE id = #{contestId}")
    int incrementRegistrationCount(@Param("contestId") long contestId);

    @Insert("""
            INSERT INTO contest_outbox (id, eventType, recipientId, contestId, objectRevision,
                status, attempts, nextAttemptAt, createdAt, sentAt, lastError)
            VALUES (#{r.id}, #{r.eventType}, #{r.recipientId}, #{r.contestId}, #{r.objectRevision},
                #{r.status}, #{r.attempts}, #{r.nextAttemptAt}, #{r.createdAt}, #{r.sentAt}, #{r.lastError})
            """)
    int insertOutbox(@Param("r") OutboxRow row);

    @Select("""
            SELECT id, eventType, recipientId, contestId, objectRevision, status, attempts,
                   nextAttemptAt, createdAt, sentAt, lastError
            FROM contest_outbox WHERE status = 'PENDING' AND nextAttemptAt <= #{now}
            ORDER BY id ASC LIMIT #{limit}
            """)
    List<OutboxRow> findPendingOutbox(@Param("now") Instant now, @Param("limit") int limit);

    @Update("""
            UPDATE contest_outbox SET status = 'SENT', sentAt = #{now}, lastError = NULL
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int markOutboxSent(@Param("id") long id, @Param("now") Instant now);

    @Update("""
            UPDATE contest_outbox SET status = #{status}, attempts = attempts + 1,
                nextAttemptAt = #{nextAttemptAt}, lastError = #{error}
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int markOutboxFailed(@Param("id") long id, @Param("status") String status,
                         @Param("error") String error, @Param("nextAttemptAt") Instant nextAttemptAt);

    @Insert("""
            INSERT INTO contest_submission_projection (id, contestId, submissionId, userId,
                problemId, position, acceptedAt, scenario, status, effectiveVerdict, verifiedVersionId,
                resultRevision, updatedAt)
            VALUES (#{r.id}, #{r.contestId}, #{r.submissionId}, #{r.userId}, #{r.problemId},
                #{r.position}, #{r.acceptedAt}, 'CONTEST', #{r.status}, #{r.effectiveVerdict},
                #{r.verifiedVersionId}, #{r.resultRevision}, #{r.updatedAt})
            ON DUPLICATE KEY UPDATE status = VALUES(status),
                effectiveVerdict = VALUES(effectiveVerdict),
                resultRevision = VALUES(resultRevision), updatedAt = VALUES(updatedAt)
            """)
    int upsertProjection(@Param("r") ProjectionRow row);

    @Select("""
            SELECT id, contestId, submissionId, userId, problemId, position, acceptedAt,
                   status, effectiveVerdict, verifiedVersionId, resultRevision, updatedAt
            FROM contest_submission_projection WHERE contestId = #{contestId}
            """)
    List<ProjectionRow> findProjections(@Param("contestId") long contestId);

    @Delete("DELETE FROM contest_standing WHERE contestId = #{contestId}")
    int clearStandings(@Param("contestId") long contestId);

    @Insert("""
            <script>
            INSERT INTO contest_standing (id, contestId, userId, solved, penalty, lastAcMs,
                perProblemJson, revision, updatedAt)
            VALUES
            <foreach collection="rows" item="s" separator=",">
                (#{s.id}, #{s.contestId}, #{s.userId}, #{s.solved}, #{s.penalty}, #{s.lastAcMs},
                 #{s.perProblemJson}, #{s.revision}, #{s.updatedAt})
            </foreach>
            </script>
            """)
    int insertStandings(@Param("rows") List<StandingRow> rows);

    @Select("""
            SELECT id, contestId, userId, solved, penalty, lastAcMs, perProblemJson, revision, updatedAt
            FROM contest_standing WHERE contestId = #{contestId}
            """)
    List<StandingRow> findStandings(@Param("contestId") long contestId);

    @Select("""
            SELECT id, contestId, userId, solved, penalty, lastAcMs, perProblemJson, revision, updatedAt
            FROM contest_standing WHERE userId = #{userId}
            """)
    List<StandingRow> findStandingsOfUser(@Param("userId") long userId);

    @Update("""
            UPDATE contest SET settlementStatus = #{status},
                settlementRevision = #{settlementRevision},
                settledResultRevision = #{settledResultRevision},
                rankRevision = #{rankRevision}, settledAt = #{settledAt}, updatedAt = #{now}
            WHERE id = #{contestId}
            """)
    int updateSettlement(@Param("contestId") long contestId, @Param("status") String status,
                         @Param("settlementRevision") long settlementRevision,
                         @Param("settledResultRevision") long settledResultRevision,
                         @Param("rankRevision") long rankRevision,
                         @Param("settledAt") Instant settledAt, @Param("now") Instant now);

    @Insert("""
            INSERT INTO contest_fixture_audit (id, contestId, action, actor, createdAt)
            VALUES (#{id}, #{contestId}, #{action}, #{actor}, #{createdAt})
            """)
    int insertFixtureAudit(@Param("id") long id, @Param("contestId") long contestId,
                           @Param("action") String action, @Param("actor") String actor,
                           @Param("createdAt") Instant createdAt);
}
