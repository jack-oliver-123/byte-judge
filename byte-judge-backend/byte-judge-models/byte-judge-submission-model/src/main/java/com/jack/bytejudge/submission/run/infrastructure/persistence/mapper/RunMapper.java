package com.jack.bytejudge.submission.run.infrastructure.persistence.mapper;

import com.jack.bytejudge.submission.run.application.port.RunRepository.RunRecord;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RunMapper {
    @Insert("""
            INSERT INTO user_run (id, userId, problemId, sourceCode, customInput, requestKey,
                payloadDigest, status, verdict, stdout, stderr, stdoutTruncated, stderrTruncated,
                expiresAt)
            VALUES (#{r.id}, #{r.userId}, #{r.problemId}, #{r.sourceCode}, #{r.customInput},
                #{r.requestKey}, #{r.payloadDigest}, #{r.status}, #{r.verdict}, #{r.stdout},
                #{r.stderr}, #{r.stdoutTruncated}, #{r.stderrTruncated},
                DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 24 HOUR))
            """)
    int insert(@Param("r") RunRecord row);

    @Select("""
            SELECT id, userId, problemId, sourceCode, customInput, requestKey, payloadDigest,
                   status, verdict, stdout, stderr, stdoutTruncated, stderrTruncated, createdAt
            FROM user_run WHERE userId = #{userId} AND requestKey = #{requestKey}
            """)
    RunRecord findByRequestKey(@Param("userId") long userId, @Param("requestKey") String requestKey);

    @Select("""
            SELECT id, userId, problemId, sourceCode, customInput, requestKey, payloadDigest,
                   status, verdict, stdout, stderr, stdoutTruncated, stderrTruncated, createdAt
            FROM user_run WHERE userId = #{userId} AND id = #{id} AND expiresAt > UTC_TIMESTAMP(3)
            """)
    RunRecord findOwned(@Param("userId") long userId, @Param("id") long id);

    @Update("""
            UPDATE user_run SET status = 'FINISHED', verdict = #{verdict}, stdout = #{stdout},
                   stderr = #{stderr}, stdoutTruncated = #{stdoutTruncated},
                   stderrTruncated = #{stderrTruncated}
            WHERE id = #{id} AND status = 'WAITING'
            """)
    int complete(@Param("id") long id, @Param("verdict") String verdict,
                 @Param("stdout") String stdout, @Param("stderr") String stderr,
                 @Param("stdoutTruncated") boolean stdoutTruncated,
                 @Param("stderrTruncated") boolean stderrTruncated);
}
