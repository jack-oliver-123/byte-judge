package com.jack.bytejudge.submission.submission.infrastructure.persistence.mapper;

import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository.SubmissionRecord;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository.RoundRecord;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import java.util.List;

/** All statements are ownership-scoped: no row is reachable without its userId. */
@Mapper
public interface SubmissionMapper {
    @Select("SELECT id, payloadDigest FROM submission WHERE userId = #{userId} AND requestKey = #{requestKey}")
    DigestRow findByRequestKey(@Param("userId") long userId, @Param("requestKey") String requestKey);

    @Insert("""
            INSERT INTO submission (id, userId, problemId, readVersionId, environmentId, language,
                sourceCode, requestKey, payloadDigest, scenario, status, effectiveVerdict, createdAt)
            VALUES (#{r.id}, #{r.userId}, #{r.problemId}, #{r.readVersionId}, #{r.environmentId},
                #{r.language}, #{r.sourceCode}, #{r.requestKey}, #{r.payloadDigest}, #{r.scenario},
                #{r.status}, #{r.effectiveVerdict}, #{r.createdAt})
            """)
    int insert(@Param("r") SubmissionRecord row);

    @Select("""
            SELECT id, userId, problemId, readVersionId, environmentId, language, sourceCode,
                   requestKey, payloadDigest, scenario, status, effectiveVerdict, createdAt
            FROM submission WHERE userId = #{userId} AND id = #{id}
            """)
    SubmissionRecord findOwned(@Param("userId") long userId, @Param("id") long id);

    @Select("""
            <script>
            SELECT id, userId, problemId, readVersionId, environmentId, language, sourceCode,
                   requestKey, payloadDigest, scenario, status, effectiveVerdict, createdAt
            FROM submission
            WHERE userId = #{userId}
            <if test="problemId != null and problemId > 0"> AND problemId = #{problemId} </if>
            <if test="verdict != null"> AND effectiveVerdict = #{verdict} </if>
            ORDER BY createdAt DESC, id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<SubmissionRecord> findPage(@Param("userId") long userId, @Param("problemId") long problemId,
                                    @Param("verdict") String verdict, @Param("offset") long offset,
                                    @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM submission WHERE userId = #{userId}
            <if test="problemId != null and problemId > 0"> AND problemId = #{problemId} </if>
            <if test="verdict != null"> AND effectiveVerdict = #{verdict} </if>
            </script>
            """)
    long count(@Param("userId") long userId, @Param("problemId") long problemId,
               @Param("verdict") String verdict);

    @Select("SELECT COUNT(*) FROM submission WHERE userId = #{userId}")
    long countAll(@Param("userId") long userId);

    @Select("""
            SELECT DISTINCT problemId FROM submission
            WHERE userId = #{userId} AND effectiveVerdict = 'AC'
            """)
    List<Long> findPassedProblemIds(@Param("userId") long userId);

    @Select("""
            SELECT id, submissionId, roundNo, status, verdict, diagnostics
            FROM submission_round
            WHERE submissionId IN (SELECT id FROM submission WHERE id = #{submissionId} AND userId = #{userId})
            ORDER BY roundNo ASC
            """)
    List<RoundRecord> findRounds(@Param("userId") long userId, @Param("submissionId") long submissionId);

    record DigestRow(long id, String payloadDigest) { }
}
