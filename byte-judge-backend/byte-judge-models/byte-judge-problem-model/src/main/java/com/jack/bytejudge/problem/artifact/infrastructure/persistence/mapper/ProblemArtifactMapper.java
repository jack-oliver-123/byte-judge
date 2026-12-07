package com.jack.bytejudge.problem.artifact.infrastructure.persistence.mapper;

import com.jack.bytejudge.problem.artifact.infrastructure.persistence.entity.ArtifactManifestEntity;
import com.jack.bytejudge.problem.artifact.infrastructure.persistence.entity.ProblemArtifactEntity;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * Manifest persistence. Stored kinds and family grouping mirror the domain enum; the database
 * cannot call {@code ArtifactKind}, so {@link #HIDDEN_OR_SAMPLE_FAMILY} encodes the SAMPLE/HIDDEN
 * split that {@code ArtifactKind.family()} defines. V3's check constraint keeps the stored names
 * aligned.
 */
@Mapper
public interface ProblemArtifactMapper {

    /**
     * Compile-time SQL fragment shared by the group queries; both must classify a kind identically.
     */
    String HIDDEN_OR_SAMPLE_FAMILY =
            "CASE WHEN kind IN ('HIDDEN_INPUT', 'HIDDEN_OUTPUT') THEN 'HIDDEN' ELSE 'SAMPLE' END";

    @Select("""
            SELECT COUNT(*) FROM problem_artifact
            WHERE draftId = #{draftId} AND kind = #{kind} AND caseOrder = #{caseOrder} AND isDelete = 0
            """)
    int countLiveSlot(@Param("draftId") long draftId, @Param("kind") String kind,
                      @Param("caseOrder") int caseOrder);

    /**
     * Sample input/output share one group and hidden input/output share another; the cap counts
     * those pairs, not individual files. {@code family} is HIDDEN or SAMPLE.
     */
    @Select("""
            SELECT COUNT(*) FROM problem_artifact
            WHERE draftId = #{draftId} AND caseOrder = #{caseOrder} AND isDelete = 0
              AND (""" + HIDDEN_OR_SAMPLE_FAMILY + ") = #{family}")
    int countLiveGroup(@Param("draftId") long draftId, @Param("family") String family,
                       @Param("caseOrder") int caseOrder);

    @Select("""
            SELECT COUNT(*) FROM (
                SELECT DISTINCT
                    (""" + HIDDEN_OR_SAMPLE_FAMILY + """
                    ) AS family,
                    caseOrder
                FROM problem_artifact
                WHERE draftId = #{draftId} AND isDelete = 0
            ) live_groups
            """)
    int countLiveGroups(@Param("draftId") long draftId);

    /**
     * A duplicate key is surfaced so the adapter can turn a lost concurrent slot race into the
     * same explicit rejection as the pre-check, never a silent replacement.
     */
    @Insert("""
            INSERT INTO problem_artifact
                (id, problemId, draftId, contentDigest, byteSize, fileName, kind, caseOrder, displayOrder)
            VALUES
                (#{artifact.id}, #{artifact.problemId}, #{artifact.draftId}, #{artifact.contentDigest},
                 #{artifact.byteSize}, #{artifact.fileName}, #{artifact.kind},
                 #{artifact.caseOrder}, #{artifact.displayOrder})
            """)
    int insert(@Param("artifact") ProblemArtifactEntity artifact);

    /**
     * Ordered by kind first so the four test-data groups stay together in the detail view; the
     * display order then orders manifests of the same kind, and the identifier breaks any
     * remaining tie deterministically. Existing rows default to displayOrder 0, so their order
     * stays the case order.
     */
    @Select("""
            SELECT id, contentDigest, byteSize, fileName, kind, caseOrder, displayOrder
            FROM problem_artifact
            WHERE problemId = #{problemId} AND isDelete = 0
            ORDER BY kind, displayOrder, caseOrder, id
            """)
    List<ArtifactManifestEntity> findLiveByProblemId(@Param("problemId") long problemId);

    @Select("""
            SELECT id, contentDigest, byteSize, fileName, kind, caseOrder, displayOrder
            FROM problem_artifact
            WHERE draftId = #{draftId} AND isDelete = 0
            ORDER BY kind, caseOrder, displayOrder, id
            """)
    List<ArtifactManifestEntity> findLiveByDraftId(@Param("draftId") long draftId);

    /**
     * Draft-scoped read: an identifier belonging to another draft is never reachable through a
     * problem route.
     */
    @Select("""
            SELECT id, contentDigest, byteSize, fileName, kind, caseOrder, displayOrder
            FROM problem_artifact
            WHERE draftId = #{draftId} AND id = #{artifactId} AND isDelete = 0
            """)
    ArtifactManifestEntity findLiveById(@Param("draftId") long draftId,
                                        @Param("artifactId") long artifactId);

    @Update("""
            UPDATE problem_artifact
            SET contentDigest = #{contentDigest}, byteSize = #{byteSize}, fileName = #{fileName},
                updatedAt = UTC_TIMESTAMP(3)
            WHERE draftId = #{draftId} AND id = #{artifactId} AND isDelete = 0
            """)
    int updateContent(@Param("draftId") long draftId, @Param("artifactId") long artifactId,
                      @Param("contentDigest") String contentDigest,
                      @Param("byteSize") long byteSize, @Param("fileName") String fileName);

    @Delete("""
            DELETE FROM problem_artifact
            WHERE draftId = #{draftId} AND id = #{artifactId} AND isDelete = 0
            """)
    int deleteLive(@Param("draftId") long draftId, @Param("artifactId") long artifactId);

    @Update("""
            UPDATE problem_artifact
            SET displayOrder = #{displayOrder}, updatedAt = UTC_TIMESTAMP(3)
            WHERE draftId = #{draftId} AND id = #{artifactId} AND isDelete = 0
            """)
    int updateDisplayOrder(@Param("draftId") long draftId, @Param("artifactId") long artifactId,
                           @Param("displayOrder") int displayOrder);
}
