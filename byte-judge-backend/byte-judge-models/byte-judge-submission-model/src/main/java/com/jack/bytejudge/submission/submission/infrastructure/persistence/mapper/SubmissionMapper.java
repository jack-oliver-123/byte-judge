package com.jack.bytejudge.submission.submission.infrastructure.persistence.mapper;

import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository.SubmissionRecord;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository.RoundRecord;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import java.time.Instant;
import java.util.List;

/** All statements are ownership-scoped: no row is reachable without its userId. */
@Mapper
public interface SubmissionMapper {
    String HISTORY_WHERE = """
            WHERE userId = #{userId}
            <if test="f.problemId != null"> AND problemId = #{f.problemId} </if>
            <if test="f.verdict != null"> AND effectiveVerdict = #{f.verdict} </if>
            <if test="f.language != null"> AND language = #{f.language} </if>
            <if test="f.status != null"> AND status = #{f.status} </if>
            <if test="f.scenario != null"> AND scenario = #{f.scenario} </if>
            <if test="f.contestId != null"> AND contestId = #{f.contestId} </if>
            <if test="f.from != null"> AND createdAt &gt;= #{f.from} </if>
            <if test="f.to != null"> AND createdAt &lt; #{f.to} </if>
            """;

    @Select("SELECT UTC_TIMESTAMP(3)")
    Instant serverTime();

    @Select("SELECT id, payloadDigest FROM submission WHERE userId = #{userId} AND requestKey = #{requestKey}")
    DigestRow findByRequestKey(@Param("userId") long userId, @Param("requestKey") String requestKey);

    @Select("""
            SELECT id, userId, problemId, readVersionId, environmentId, language, sourceCode,
                   requestKey, payloadDigest, scenario, contestId, verifiedVersionId,
                   verifiedEnvironmentId, status, effectiveVerdict, resultRevision, createdAt
            FROM submission WHERE userId = #{userId} AND requestKey = #{requestKey}
            """)
    com.jack.bytejudge.submission.contest.application.port.ContestSubmissionRepository.ContestSubmissionRow
        findContestByRequestKey(@Param("userId") long userId, @Param("requestKey") String requestKey);

    @Insert("""
            INSERT INTO submission (id, userId, problemId, readVersionId, environmentId, language,
                sourceCode, requestKey, payloadDigest, scenario, contestId, verifiedVersionId,
                verifiedEnvironmentId, status, effectiveVerdict, resultRevision, createdAt)
            VALUES (#{r.id}, #{r.userId}, #{r.problemId}, #{r.readVersionId}, #{r.environmentId},
                #{r.language}, #{r.sourceCode}, #{r.requestKey}, #{r.payloadDigest}, #{r.scenario},
                #{r.contestId}, #{r.verifiedVersionId}, #{r.verifiedEnvironmentId},
                #{r.status}, #{r.effectiveVerdict}, #{r.resultRevision}, #{r.createdAt})
            """)
    int insertContest(
            @Param("r") com.jack.bytejudge.submission.contest.application.port.ContestSubmissionRepository.ContestSubmissionRow row);

    @Select("""
            SELECT id, userId, problemId, readVersionId, environmentId, language, sourceCode,
                   requestKey, payloadDigest, scenario, contestId, verifiedVersionId,
                   verifiedEnvironmentId, status, effectiveVerdict, resultRevision, createdAt
            FROM submission WHERE contestId = #{contestId} AND scenario = 'CONTEST'
            ORDER BY createdAt ASC, id ASC
            """)
    List<com.jack.bytejudge.submission.contest.application.port.ContestSubmissionRepository.ContestSubmissionRow>
        findOfficial(@Param("contestId") long contestId);

    @Select("""
            SELECT COUNT(*) FROM submission
            WHERE contestId = #{contestId} AND scenario = 'CONTEST'
              AND (status <> 'FINISHED' OR effectiveVerdict IS NULL)
            """)
    int countActiveOfficial(@Param("contestId") long contestId);

    @Select("""
            SELECT COALESCE(SUM(resultRevision), 0) FROM submission
            WHERE contestId = #{contestId} AND scenario = 'CONTEST'
            """)
    long sumResultRevision(@Param("contestId") long contestId);

    @Update("""
            UPDATE submission SET status = 'FINISHED', effectiveVerdict = #{verdict},
                resultRevision = resultRevision + 1
            WHERE id = #{submissionId} AND status = 'WAITING'
            """)
    int completeAndRevise(@Param("submissionId") long submissionId, @Param("verdict") String verdict);

    @Update("""
            UPDATE submission SET effectiveVerdict = #{verdict},
                resultRevision = resultRevision + 1, updatedAt = UTC_TIMESTAMP(3)
            WHERE id = #{submissionId} AND contestId = #{contestId}
              AND scenario = 'CONTEST' AND status = 'FINISHED'
            """)
    int reviseOfficial(@Param("contestId") long contestId, @Param("submissionId") long submissionId,
                       @Param("verdict") String verdict);

    @Select("SELECT COALESCE(MAX(roundNo), 0) FROM submission_round WHERE submissionId = #{submissionId}")
    int maxRoundNo(@Param("submissionId") long submissionId);

    @Insert("""
            INSERT INTO submission (id, userId, problemId, readVersionId, environmentId, language,
                sourceCode, requestKey, payloadDigest, scenario, status, effectiveVerdict)
            VALUES (#{r.id}, #{r.userId}, #{r.problemId}, #{r.readVersionId}, #{r.environmentId},
                #{r.language}, #{r.sourceCode}, #{r.requestKey}, #{r.payloadDigest}, #{r.scenario},
                #{r.status}, #{r.effectiveVerdict})
            """)
    int insert(@Param("r") SubmissionRecord row);

    @Update("""
            UPDATE submission SET verifiedVersionId = #{versionId},
                verifiedEnvironmentId = #{environmentId},
                contestId = COALESCE(#{contestId}, contestId)
            WHERE id = #{submissionId} AND verifiedVersionId IS NULL AND status = 'WAITING'
            """)
    int bindExecution(@Param("submissionId") long submissionId, @Param("versionId") long versionId,
                      @Param("environmentId") String environmentId, @Param("contestId") Long contestId);

    @Select("""
            SELECT id, userId, problemId, readVersionId, environmentId, language, sourceCode,
                   requestKey, payloadDigest, scenario, contestId, verifiedVersionId,
                   verifiedEnvironmentId, status, effectiveVerdict, createdAt
            FROM submission WHERE userId = #{userId} AND id = #{id}
            """)
    SubmissionRecord findOwned(@Param("userId") long userId, @Param("id") long id);

    @Select("""
            <script>
            SELECT id, userId, problemId, readVersionId, environmentId, language, sourceCode,
                   requestKey, payloadDigest, scenario, contestId, verifiedVersionId,
                   verifiedEnvironmentId, status, effectiveVerdict, createdAt
            FROM submission
            """ + HISTORY_WHERE + """
            ORDER BY createdAt DESC, id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<SubmissionRecord> findPage(@Param("userId") long userId,
                                    @Param("f") com.jack.bytejudge.submission.submission.application.HistoryFilters filters,
                                    @Param("offset") long offset, @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM submission
            """ + HISTORY_WHERE + """
            </script>
            """)
    long count(@Param("userId") long userId,
               @Param("f") com.jack.bytejudge.submission.submission.application.HistoryFilters filters);

    @Select("SELECT COUNT(*) FROM submission WHERE userId = #{userId}")
    long countAll(@Param("userId") long userId);

    @Select("""
            SELECT DISTINCT problemId FROM submission
            WHERE userId = #{userId} AND effectiveVerdict = 'AC'
            """)
    List<Long> findPassedProblemIds(@Param("userId") long userId);

    @Select("SELECT COUNT(*) FROM submission_round WHERE submissionId = #{submissionId}")
    int hasRounds(@Param("submissionId") long submissionId);

    @Update("UPDATE submission SET status = 'FINISHED', effectiveVerdict = #{verdict} "
            + "WHERE id = #{submissionId} AND status = 'WAITING'")
    int finish(@Param("submissionId") long submissionId, @Param("verdict") String verdict);

    @Insert("""
            INSERT INTO submission_round (id, submissionId, roundNo, status, verdict, diagnostics)
            VALUES (#{id}, #{submissionId}, 1, 'FINISHED', #{verdict}, #{diagnostics})
            """)
    int insertRound(@Param("id") long id, @Param("submissionId") long submissionId,
                    @Param("verdict") String verdict, @Param("diagnostics") String diagnostics);

    @Insert("""
            INSERT INTO submission_round (id, submissionId, roundNo, status, verdict, diagnostics)
            VALUES (#{id}, #{submissionId}, #{roundNo}, 'FINISHED', #{verdict}, #{diagnostics})
            """)
    int insertRoundWithNo(@Param("id") long id, @Param("submissionId") long submissionId,
                          @Param("roundNo") int roundNo, @Param("verdict") String verdict,
                          @Param("diagnostics") String diagnostics);

    @Select("""
            SELECT id, submissionId, roundNo, status, verdict, diagnostics
            FROM submission_round
            WHERE submissionId IN (SELECT id FROM submission WHERE id = #{submissionId} AND userId = #{userId})
            ORDER BY roundNo ASC
            """)
    List<RoundRecord> findRounds(@Param("userId") long userId, @Param("submissionId") long submissionId);

    record DigestRow(long id, String payloadDigest) { }
}
