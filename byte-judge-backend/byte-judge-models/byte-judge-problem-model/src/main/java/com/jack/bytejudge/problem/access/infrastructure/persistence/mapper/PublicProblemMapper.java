package com.jack.bytejudge.problem.access.infrastructure.persistence.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * Public catalogue SQL. The FROM clause deliberately joins the frozen snapshot via
 * {@code problem.currentVersionId}; the live {@code problem_draft} is never consulted, so an edit
 * made after publication cannot leak into the C-side list.
 */
@Mapper
public interface PublicProblemMapper {
    JsonMapper JSON = JsonMapper.builder().build();
    TypeReference<List<String>> TAG_LIST = new TypeReference<>() {
    };
    String VISIBLE = """
            FROM problem p
            JOIN problem_version v ON v.id = p.currentVersionId AND v.status = 'PUBLISHED'
              AND v.snapshotState = 'CAPTURED'
            JOIN problem_version_snapshot s ON s.versionId = v.id
            WHERE p.status = 'PUBLISHED' AND p.isDelete = 0
            """;

    @Select("""
            <script>
            SELECT p.id AS problemId, v.id AS versionId, p.problemNo, v.versionNo, s.title, s.difficulty,
                   CAST(s.tags AS CHAR) AS tags
            """ + VISIBLE + """
            <choose>
              <when test="keywords != null and keywords.size() > 0">
                <foreach collection="keywords" item="word" open="AND (" close=")" separator=" AND ">
                  (p.problemNo LIKE CONCAT('%', #{word}, '%') ESCAPE '!'
                   OR s.title LIKE CONCAT('%', #{word}, '%') ESCAPE '!'
                   OR s.statement LIKE CONCAT('%', #{word}, '%') ESCAPE '!'
                   OR s.inputDescription LIKE CONCAT('%', #{word}, '%') ESCAPE '!'
                   OR s.outputDescription LIKE CONCAT('%', #{word}, '%') ESCAPE '!')
                </foreach>
              </when>
            </choose>
            <if test="difficulty != null"> AND s.difficulty = #{difficulty} </if>
            <foreach collection="tags" item="tag">
              AND JSON_CONTAINS(s.tags, JSON_QUOTE(#{tag}))
            </foreach>
            ORDER BY p.problemNo ASC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<PublicProblemRow> findPage(@Param("keywords") List<String> keywords,
                                    @Param("difficulty") String difficulty,
                                    @Param("tags") List<String> tags,
                                    @Param("offset") long offset, @Param("limit") int limit);

    @Select("""
            <script>
            SELECT p.id AS problemId, v.id AS versionId, p.problemNo, v.versionNo, s.title, s.difficulty,
                   CAST(s.tags AS CHAR) AS tags
            """ + VISIBLE + """
            <choose>
              <when test="keywords != null and keywords.size() > 0">
                <foreach collection="keywords" item="word" open="AND (" close=")" separator=" AND ">
                  (p.problemNo LIKE CONCAT('%', #{word}, '%') ESCAPE '!'
                   OR s.title LIKE CONCAT('%', #{word}, '%') ESCAPE '!'
                   OR s.statement LIKE CONCAT('%', #{word}, '%') ESCAPE '!'
                   OR s.inputDescription LIKE CONCAT('%', #{word}, '%') ESCAPE '!'
                   OR s.outputDescription LIKE CONCAT('%', #{word}, '%') ESCAPE '!')
                </foreach>
              </when>
            </choose>
            <if test="difficulty != null"> AND s.difficulty = #{difficulty} </if>
            <foreach collection="tags" item="tag">
              AND JSON_CONTAINS(s.tags, JSON_QUOTE(#{tag}))
            </foreach>
            ORDER BY p.problemNo ASC
            </script>
            """)
    List<PublicProblemRow> findAll(@Param("keywords") List<String> keywords,
                                   @Param("difficulty") String difficulty,
                                   @Param("tags") List<String> tags);

    @Select("""
            <script>
            SELECT COUNT(*)
            """ + VISIBLE + """
            <choose>
              <when test="keywords != null and keywords.size() > 0">
                <foreach collection="keywords" item="word" open="AND (" close=")" separator=" AND ">
                  (p.problemNo LIKE CONCAT('%', #{word}, '%') ESCAPE '!'
                   OR s.title LIKE CONCAT('%', #{word}, '%') ESCAPE '!'
                   OR s.statement LIKE CONCAT('%', #{word}, '%') ESCAPE '!'
                   OR s.inputDescription LIKE CONCAT('%', #{word}, '%') ESCAPE '!'
                   OR s.outputDescription LIKE CONCAT('%', #{word}, '%') ESCAPE '!')
                </foreach>
              </when>
            </choose>
            <if test="difficulty != null"> AND s.difficulty = #{difficulty} </if>
            <foreach collection="tags" item="tag">
              AND JSON_CONTAINS(s.tags, JSON_QUOTE(#{tag}))
            </foreach>
            </script>
            """)
    long count(@Param("keywords") List<String> keywords, @Param("difficulty") String difficulty,
               @Param("tags") List<String> tags);

    @Select("""
            SELECT p.id AS problemId, v.id AS versionId, p.problemNo, v.versionNo, s.title, s.difficulty,
                   CAST(s.tags AS CHAR) AS tags
            """ + VISIBLE + " AND p.id = #{problemId}")
    PublicProblemRow findVisible(@Param("problemId") long problemId);

    @Select("""
            SELECT p.id
            """ + VISIBLE + """
              AND p.problemNo < #{problemNo}
            ORDER BY p.problemNo DESC LIMIT 1
            """)
    Long previousProblemId(@Param("problemNo") long problemNo);

    @Select("""
            SELECT p.id
            """ + VISIBLE + """
              AND p.problemNo > #{problemNo}
            ORDER BY p.problemNo ASC LIMIT 1
            """)
    Long nextProblemId(@Param("problemNo") long problemNo);

    record PublicProblemRow(long problemId, long versionId, int problemNo, int versionNo, String title,
                            String difficulty, String tags) {
        public List<String> tagList() {
            if (tags == null || tags.isBlank()) {
                return List.of();
            }
            return JSON.readValue(tags, TAG_LIST);
        }
    }
}
