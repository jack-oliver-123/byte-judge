package com.jack.bytejudge.problem.publication.infrastructure.persistence.mapper;

import com.jack.bytejudge.problem.publication.infrastructure.persistence.entity.ProblemVersionRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * Version-row and publication-pointer SQL. Every pointer statement is a CAS on {@code
 * problem.status}, so the served version and the status can never disagree: the row is published
 * only from {@code DRAFT} and withdrawn only from {@code PUBLISHED}. The generated {@code
 * publishedProblemId} column is never written here; MySQL derives it from {@code status}.
 */
@Mapper
public interface ProblemVersionMapper {

    String COLUMNS = """
            id, problemId, versionNo, draftId, draftRevision, contentDigest, language,
            environmentId, validationRoundId, status, publishedById, publishedAt,
            withdrawnById, withdrawnAt
            """;

    /** Resolved through the pointer, so "served" and "currentVersionId" cannot drift apart. */
    @Select("""
            SELECT v.id, v.problemId, v.versionNo, v.draftId, v.draftRevision, v.contentDigest,
                   v.language, v.environmentId, v.validationRoundId, v.status, v.publishedById,
                   v.publishedAt, v.withdrawnById, v.withdrawnAt
            FROM problem_version v
            JOIN problem p ON p.currentVersionId = v.id
            WHERE p.id = #{problemId} AND v.status = 'PUBLISHED'
            """)
    ProblemVersionRow findCurrent(@Param("problemId") long problemId);

    @Select("SELECT " + COLUMNS + " FROM problem_version "
            + "WHERE problemId = #{problemId} AND status = 'WITHDRAWN' "
            + "ORDER BY withdrawnAt DESC, id DESC LIMIT 1")
    ProblemVersionRow findLatestWithdrawn(@Param("problemId") long problemId);

    @Select("SELECT COALESCE(MAX(versionNo), 0) + 1 FROM problem_version WHERE problemId = #{problemId}")
    int nextVersionNo(@Param("problemId") long problemId);

    @Insert("""
            INSERT INTO problem_version
                (id, problemId, versionNo, draftId, draftRevision, contentDigest, language,
                 environmentId, validationRoundId, status, publishedById, publishedAt)
            VALUES
                (#{id}, #{problemId}, #{versionNo}, #{draftId}, #{draftRevision}, #{contentDigest},
                 #{language}, #{environmentId}, #{validationRoundId}, 'PUBLISHED',
                 #{operatorId}, #{publishedAt})
            """)
    int insert(@Param("id") long id, @Param("problemId") long problemId,
               @Param("versionNo") int versionNo, @Param("draftId") long draftId,
               @Param("draftRevision") long draftRevision, @Param("contentDigest") String contentDigest,
               @Param("language") String language, @Param("environmentId") String environmentId,
               @Param("validationRoundId") long validationRoundId, @Param("operatorId") long operatorId,
               @Param("publishedAt") LocalDateTime publishedAt);

    @Update("""
            UPDATE problem_version
            SET status = 'WITHDRAWN', withdrawnById = #{operatorId}, withdrawnAt = #{at},
                updatedAt = #{at}
            WHERE id = #{versionId} AND status = 'PUBLISHED'
            """)
    int markWithdrawn(@Param("versionId") long versionId, @Param("operatorId") long operatorId,
                      @Param("at") LocalDateTime at);

    @Update("""
            UPDATE problem
            SET status = 'PUBLISHED', everPublished = 1, currentVersionId = #{versionId},
                updatedAt = #{at}
            WHERE id = #{problemId} AND status = 'DRAFT' AND isDelete = 0
            """)
    int attachPublishedVersion(@Param("problemId") long problemId,
                              @Param("versionId") long versionId,
                              @Param("at") LocalDateTime at);

    @Update("""
            UPDATE problem
            SET status = 'DRAFT', currentVersionId = NULL, updatedAt = #{at}
            WHERE id = #{problemId} AND status = 'PUBLISHED' AND currentVersionId = #{versionId}
              AND isDelete = 0
            """)
    int detachPublishedVersion(@Param("problemId") long problemId,
                               @Param("versionId") long versionId,
                               @Param("at") LocalDateTime at);
}
