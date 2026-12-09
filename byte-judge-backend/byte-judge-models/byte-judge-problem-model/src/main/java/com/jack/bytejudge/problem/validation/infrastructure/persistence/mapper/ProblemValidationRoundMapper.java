package com.jack.bytejudge.problem.validation.infrastructure.persistence.mapper;

import com.jack.bytejudge.problem.validation.infrastructure.persistence.entity.ValidationRoundRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/** Round-row SQL. Identifiers and roundNo are allocated by the caller under the draft row lock. */
@Mapper
public interface ProblemValidationRoundMapper {

    String COLUMNS = """
            id, problemId, draftId, draftRevision, contentDigest, language, environmentId,
            roundNo, status, startedAt, finishedAt, resultSummary, failureReason,
            createdById, createdAt, updatedById, updatedAt
            """;

    @Select("""
            SELECT COALESCE(MAX(roundNo), 0) + 1
            FROM problem_validation_round
            WHERE draftId = #{draftId} AND draftRevision = #{draftRevision}
              AND contentDigest = #{contentDigest} AND language = #{language}
              AND environmentId = #{environmentId}
            """)
    int nextRoundNo(@Param("draftId") long draftId, @Param("draftRevision") long draftRevision,
                    @Param("contentDigest") String contentDigest, @Param("language") String language,
                    @Param("environmentId") String environmentId);

    @Insert("""
            INSERT INTO problem_validation_round
                (id, problemId, draftId, draftRevision, contentDigest, language, environmentId,
                 roundNo, status, startedAt, createdById, updatedById)
            VALUES
                (#{id}, #{problemId}, #{draftId}, #{draftRevision}, #{contentDigest},
                 #{language}, #{environmentId}, #{roundNo}, #{status}, #{startedAt},
                 #{operatorId}, #{operatorId})
            """)
    int insertRound(@Param("id") long id, @Param("problemId") long problemId,
                    @Param("draftId") long draftId, @Param("draftRevision") long draftRevision,
                    @Param("contentDigest") String contentDigest, @Param("language") String language,
                    @Param("environmentId") String environmentId, @Param("roundNo") int roundNo,
                    @Param("status") String status, @Param("startedAt") LocalDateTime startedAt,
                    @Param("operatorId") long operatorId);

    @Select("SELECT " + COLUMNS + " FROM problem_validation_round "
            + "WHERE problemId = #{problemId} AND id = #{roundId} FOR UPDATE")
    ValidationRoundRow lockRound(@Param("problemId") long problemId, @Param("roundId") long roundId);

    @Select("SELECT " + COLUMNS + " FROM problem_validation_round "
            + "WHERE problemId = #{problemId} ORDER BY startedAt DESC, id DESC LIMIT 1")
    ValidationRoundRow findLatest(@Param("problemId") long problemId);

    @Select("SELECT " + COLUMNS + " FROM problem_validation_round "
            + "WHERE problemId = #{problemId} AND id = #{roundId}")
    ValidationRoundRow findRound(@Param("problemId") long problemId, @Param("roundId") long roundId);

    @Select("SELECT " + COLUMNS + " FROM problem_validation_round "
            + "WHERE problemId = #{problemId} AND status = 'INVALIDATED' "
            + "ORDER BY updatedAt DESC, id DESC LIMIT 1")
    ValidationRoundRow findLatestInvalidated(@Param("problemId") long problemId);

    /** The publish gate's proof lookup: every frozen fact must match, and only PASSED counts. */
    @Select("SELECT " + COLUMNS + " FROM problem_validation_round "
            + "WHERE problemId = #{problemId} AND status = 'PASSED' "
            + "AND draftRevision = #{draftRevision} AND contentDigest = #{contentDigest} "
            + "AND language = #{language} AND environmentId = #{environmentId} "
            + "ORDER BY startedAt DESC, id DESC LIMIT 1")
    ValidationRoundRow findPassedRound(@Param("problemId") long problemId,
                                       @Param("draftRevision") long draftRevision,
                                       @Param("contentDigest") String contentDigest,
                                       @Param("language") String language,
                                       @Param("environmentId") String environmentId);

    /** Classification helper for a refused publish: the newest pass on this revision, if any. */
    @Select("SELECT " + COLUMNS + " FROM problem_validation_round "
            + "WHERE problemId = #{problemId} AND status = 'PASSED' "
            + "AND draftRevision = #{draftRevision} "
            + "ORDER BY startedAt DESC, id DESC LIMIT 1")
    ValidationRoundRow findLatestPassedRound(@Param("problemId") long problemId,
                                             @Param("draftRevision") long draftRevision);

    @Update("""
            UPDATE problem_validation_round
            SET status = 'INVALIDATED', failureReason = #{reason},
                updatedById = #{operatorId}, updatedAt = #{at}
            WHERE problemId = #{problemId} AND draftId = #{draftId}
              AND status IN ('RUNNING', 'PASSED', 'FAILED')
            """)
    int invalidateDraft(@Param("problemId") long problemId, @Param("draftId") long draftId,
                        @Param("at") LocalDateTime at, @Param("operatorId") long operatorId,
                        @Param("reason") String reason);

    @Update("""
            UPDATE problem_validation_round
            SET status = #{status}, resultSummary = #{resultSummary},
                failureReason = #{failureReason}, finishedAt = #{at},
                updatedById = #{operatorId}, updatedAt = #{at}
            WHERE id = #{roundId} AND status = 'RUNNING'
            """)
    int finishRound(@Param("roundId") long roundId, @Param("status") String status,
                    @Param("resultSummary") String resultSummary,
                    @Param("failureReason") String failureReason, @Param("at") LocalDateTime at,
                    @Param("operatorId") long operatorId);
}
