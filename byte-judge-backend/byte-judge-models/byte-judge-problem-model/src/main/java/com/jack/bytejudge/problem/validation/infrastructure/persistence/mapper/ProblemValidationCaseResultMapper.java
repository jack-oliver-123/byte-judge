package com.jack.bytejudge.problem.validation.infrastructure.persistence.mapper;

import com.jack.bytejudge.problem.validation.infrastructure.persistence.entity.ValidationCaseResultRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/** Frozen test-data case rows; verdicts are written only on a valid write-back. */
@Mapper
public interface ProblemValidationCaseResultMapper {

    @Insert("""
            INSERT INTO problem_validation_case_result
                (id, roundId, caseNo, kind, caseOrder, displayOrder, artifactDigest)
            VALUES
                (#{id}, #{roundId}, #{caseNo}, #{kind}, #{caseOrder},
                 #{displayOrder}, #{artifactDigest})
            """)
    int insert(@Param("id") long id, @Param("roundId") long roundId, @Param("caseNo") int caseNo,
               @Param("kind") String kind, @Param("caseOrder") int caseOrder,
               @Param("displayOrder") int displayOrder, @Param("artifactDigest") String artifactDigest);

    @Select("""
            SELECT id, roundId, caseNo, kind, caseOrder, displayOrder, artifactDigest,
                   verdict, evidenceSummary, failureReason
            FROM problem_validation_case_result
            WHERE roundId = #{roundId}
            ORDER BY caseNo
            """)
    List<ValidationCaseResultRow> findByRoundId(@Param("roundId") long roundId);

    @Update("""
            UPDATE problem_validation_case_result
            SET verdict = #{verdict}, evidenceSummary = #{evidenceSummary},
                failureReason = #{failureReason}
            WHERE roundId = #{roundId} AND caseNo = #{caseNo}
            """)
    int updateVerdict(@Param("roundId") long roundId, @Param("caseNo") int caseNo,
                      @Param("verdict") String verdict, @Param("evidenceSummary") String evidenceSummary,
                      @Param("failureReason") String failureReason);
}
