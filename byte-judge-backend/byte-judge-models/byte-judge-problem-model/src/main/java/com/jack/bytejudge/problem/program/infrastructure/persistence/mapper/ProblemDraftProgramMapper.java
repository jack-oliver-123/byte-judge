package com.jack.bytejudge.problem.program.infrastructure.persistence.mapper;

import com.jack.bytejudge.problem.program.infrastructure.persistence.entity.ProgramInsertRow;
import com.jack.bytejudge.problem.program.infrastructure.persistence.entity.ProgramRow;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * Program persistence. Every statement is draft-scoped, so a program cannot be reached through a
 * draft that does not own it; V7's unique key (draftId, language) and its check constraints keep
 * the stored language, digest shape and byte bound aligned with the domain rules.
 */
@Mapper
public interface ProblemDraftProgramMapper {

    @Select("""
            SELECT id, language, contentDigest, byteSize, fileName, updatedAt
            FROM problem_draft_program
            WHERE draftId = #{draftId} AND language = #{language}
            """)
    ProgramRow find(@Param("draftId") long draftId, @Param("language") String language);

    @Select("""
            SELECT id, language, contentDigest, byteSize, fileName, updatedAt
            FROM problem_draft_program
            WHERE draftId = #{draftId}
            ORDER BY language
            """)
    List<ProgramRow> findByDraftId(@Param("draftId") long draftId);

    /**
     * A duplicate key is surfaced so the adapter can turn a lost concurrent registration race into
     * the same explicit rejection as the pre-check, never a silent replacement.
     */
    @Insert("""
            INSERT INTO problem_draft_program
                (id, draftId, language, contentDigest, byteSize, fileName, createdById, updatedById)
            VALUES
                (#{row.id}, #{row.draftId}, #{row.language}, #{row.contentDigest}, #{row.byteSize},
                 #{row.fileName}, #{row.operatorId}, #{row.operatorId})
            """)
    int insert(@Param("row") ProgramInsertRow row);

    @Update("""
            UPDATE problem_draft_program
            SET contentDigest = #{contentDigest}, byteSize = #{byteSize}, fileName = #{fileName},
                updatedById = #{updatedById}, updatedAt = UTC_TIMESTAMP(3)
            WHERE draftId = #{draftId} AND language = #{language}
            """)
    int replaceContent(@Param("draftId") long draftId, @Param("language") String language,
                       @Param("contentDigest") String contentDigest, @Param("byteSize") long byteSize,
                       @Param("fileName") String fileName, @Param("updatedById") long updatedById);

    @Delete("""
            DELETE FROM problem_draft_program
            WHERE draftId = #{draftId} AND language = #{language}
            """)
    int delete(@Param("draftId") long draftId, @Param("language") String language);
}
