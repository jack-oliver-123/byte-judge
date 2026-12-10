package com.jack.bytejudge.problem.publication.infrastructure.persistence.mapper;

import com.jack.bytejudge.problem.publication.infrastructure.persistence.entity.ProblemVersionRow;
import com.jack.bytejudge.problem.publication.infrastructure.persistence.entity.VersionArtifactRow;
import com.jack.bytejudge.problem.publication.infrastructure.persistence.entity.VersionProgramRow;
import com.jack.bytejudge.problem.publication.infrastructure.persistence.entity.VersionSnapshotRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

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
            environmentId, validationRoundId, status, snapshotState, publishedById, publishedAt,
            withdrawnById, withdrawnAt
            """;

    /** Resolved through the pointer, so "served" and "currentVersionId" cannot drift apart. */
    @Select("""
            SELECT v.id, v.problemId, v.versionNo, v.draftId, v.draftRevision, v.contentDigest,
                   v.language, v.environmentId, v.validationRoundId, v.status, v.snapshotState,
                   v.publishedById, v.publishedAt, v.withdrawnById, v.withdrawnAt
            FROM problem_version v
            JOIN problem p ON p.currentVersionId = v.id
            WHERE p.id = #{problemId} AND v.status = 'PUBLISHED'
            """)
    ProblemVersionRow findCurrent(@Param("problemId") long problemId);

    /** Any version of the problem by number, served or withdrawn; the read path is per version. */
    @Select("SELECT " + COLUMNS + " FROM problem_version "
            + "WHERE problemId = #{problemId} AND versionNo = #{versionNo}")
    ProblemVersionRow findByProblemAndVersionNo(@Param("problemId") long problemId,
                                                @Param("versionNo") int versionNo);

    @Select("SELECT " + COLUMNS + " FROM problem_version WHERE id = #{versionId}")
    ProblemVersionRow findById(@Param("versionId") long versionId);

    @Select("SELECT " + COLUMNS + " FROM problem_version "
            + "WHERE problemId = #{problemId} AND status = 'WITHDRAWN' "
            + "ORDER BY withdrawnAt DESC, id DESC LIMIT 1")
    ProblemVersionRow findLatestWithdrawn(@Param("problemId") long problemId);

    @Select("SELECT COALESCE(MAX(versionNo), 0) + 1 FROM problem_version WHERE problemId = #{problemId}")
    int nextVersionNo(@Param("problemId") long problemId);

    /**
     * The version row is written with its snapshot in the same transaction, so it is born
     * {@code CAPTURED}; the column has no way to become {@code UNRECOVERABLE}, which is reserved for
     * rows that predate V9.
     */
    @Insert("""
            INSERT INTO problem_version
                (id, problemId, versionNo, draftId, draftRevision, contentDigest, language,
                 environmentId, validationRoundId, status, snapshotState, publishedById, publishedAt)
            VALUES
                (#{id}, #{problemId}, #{versionNo}, #{draftId}, #{draftRevision}, #{contentDigest},
                 #{language}, #{environmentId}, #{validationRoundId}, 'PUBLISHED', 'CAPTURED',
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

    // ---------------------------------------------------------------------------------------
    // Version content snapshot (V9). Insert and select only: there is deliberately no UPDATE and
    // no DELETE for these three tables, because a snapshot is what an old version is served from
    // and rewriting it would silently change published content. The absence is the immutability
    // guarantee on the write side; see ProblemVersionSnapshotImmutabilityTest.
    // ---------------------------------------------------------------------------------------

    @Insert("""
            INSERT INTO problem_version_snapshot
                (versionId, problemId, draftId, draftRevision, title, statement, inputDescription,
                 outputDescription, difficulty, tags, timeLimitCpuMs, timeLimitWallMs,
                 memoryLimitMiB, language, environmentId, contentDigest)
            VALUES
                (#{versionId}, #{problemId}, #{draftId}, #{draftRevision}, #{title}, #{statement},
                 #{inputDescription}, #{outputDescription}, #{difficulty}, CAST(#{tags} AS JSON),
                 #{timeLimitCpuMs}, #{timeLimitWallMs}, #{memoryLimitMiB}, #{language},
                 #{environmentId}, #{contentDigest})
            """)
    int insertSnapshot(@Param("versionId") long versionId, @Param("problemId") long problemId,
                       @Param("draftId") long draftId, @Param("draftRevision") long draftRevision,
                       @Param("title") String title, @Param("statement") String statement,
                       @Param("inputDescription") String inputDescription,
                       @Param("outputDescription") String outputDescription,
                       @Param("difficulty") String difficulty, @Param("tags") String tags,
                       @Param("timeLimitCpuMs") Integer timeLimitCpuMs,
                       @Param("timeLimitWallMs") Integer timeLimitWallMs,
                       @Param("memoryLimitMiB") Integer memoryLimitMiB,
                       @Param("language") String language,
                       @Param("environmentId") String environmentId,
                       @Param("contentDigest") String contentDigest);

    @Insert("""
            INSERT INTO problem_version_artifact
                (versionId, artifactId, kind, caseOrder, displayOrder, contentDigest, byteSize,
                 fileName)
            VALUES
                (#{versionId}, #{artifactId}, #{kind}, #{caseOrder}, #{displayOrder},
                 #{contentDigest}, #{byteSize}, #{fileName})
            """)
    int insertSnapshotArtifact(@Param("versionId") long versionId,
                               @Param("artifactId") long artifactId, @Param("kind") String kind,
                               @Param("caseOrder") int caseOrder,
                               @Param("displayOrder") int displayOrder,
                               @Param("contentDigest") String contentDigest,
                               @Param("byteSize") long byteSize, @Param("fileName") String fileName);

    @Insert("""
            INSERT INTO problem_version_program
                (versionId, programId, language, contentDigest, byteSize, fileName)
            VALUES
                (#{versionId}, #{programId}, #{language}, #{contentDigest}, #{byteSize},
                 #{fileName})
            """)
    int insertSnapshotProgram(@Param("versionId") long versionId,
                              @Param("programId") long programId,
                              @Param("language") String language,
                              @Param("contentDigest") String contentDigest,
                              @Param("byteSize") long byteSize, @Param("fileName") String fileName);

    @Select("""
            SELECT versionId, problemId, draftId, draftRevision, title, statement, inputDescription,
                   outputDescription, difficulty, CAST(tags AS CHAR), timeLimitCpuMs,
                   timeLimitWallMs, memoryLimitMiB, language, environmentId, contentDigest,
                   createdAt
            FROM problem_version_snapshot
            WHERE versionId = #{versionId}
            """)
    VersionSnapshotRow findSnapshot(@Param("versionId") long versionId);

    /** Ordered exactly as the fingerprint orders it, so a rebuild compares like with like. */
    @Select("""
            SELECT versionId, artifactId, kind, caseOrder, displayOrder, contentDigest, byteSize,
                   fileName
            FROM problem_version_artifact
            WHERE versionId = #{versionId}
            ORDER BY kind, caseOrder, displayOrder, artifactId
            """)
    List<VersionArtifactRow> findSnapshotArtifacts(@Param("versionId") long versionId);

    @Select("""
            SELECT versionId, programId, language, contentDigest, byteSize, fileName
            FROM problem_version_program
            WHERE versionId = #{versionId}
            ORDER BY language, contentDigest
            """)
    List<VersionProgramRow> findSnapshotPrograms(@Param("versionId") long versionId);
}
