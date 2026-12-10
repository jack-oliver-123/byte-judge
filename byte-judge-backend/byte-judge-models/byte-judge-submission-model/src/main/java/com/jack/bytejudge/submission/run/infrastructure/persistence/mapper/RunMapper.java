package com.jack.bytejudge.submission.run.infrastructure.persistence.mapper;

import com.jack.bytejudge.submission.run.application.port.RunRepository.RunRecord;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RunMapper {
    @Insert("""
            INSERT INTO user_run (id, userId, problemId, sourceCode, customInput, requestKey,
                payloadDigest, status, verdict, stdout, stderr, stdoutTruncated, stderrTruncated,
                createdAt, expiresAt)
            VALUES (#{r.id}, #{r.userId}, #{r.problemId}, #{r.sourceCode}, #{r.customInput},
                #{r.requestKey}, #{r.payloadDigest}, #{r.status}, #{r.verdict}, #{r.stdout},
                #{r.stderr}, #{r.stdoutTruncated}, #{r.stderrTruncated}, #{r.createdAt},
                DATE_ADD(#{r.createdAt}, INTERVAL 24 HOUR))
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
}
