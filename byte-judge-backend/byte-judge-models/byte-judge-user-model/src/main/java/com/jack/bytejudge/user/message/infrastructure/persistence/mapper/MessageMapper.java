package com.jack.bytejudge.user.message.infrastructure.persistence.mapper;

import com.jack.bytejudge.user.message.domain.ContestEvent;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface MessageMapper {
    @Select("SELECT 1 FROM user_account WHERE id = #{recipientId}")
    Long recipientExists(@Param("recipientId") long recipientId);

    @Insert("""
            INSERT INTO user_message
                (recipient_id, event_type, contest_id, object_revision, title, summary, target_path)
            VALUES (#{recipientId}, #{eventType}, #{contestId}, #{revision}, #{title}, #{summary}, #{targetPath})
            """)
    int deliver(@Param("recipientId") long recipientId, @Param("eventType") String eventType,
                @Param("contestId") long contestId, @Param("revision") long revision,
                @Param("title") String title, @Param("summary") String summary,
                @Param("targetPath") String targetPath);

    @Select("""
            SELECT id, recipient_id AS recipientId, event_type AS eventType, contest_id AS contestId,
                   title, summary, created_at AS createdAt, read_at AS readAt, target_path AS targetPath
            FROM user_message
            WHERE recipient_id = #{recipientId} AND id = #{id} AND deleted_at IS NULL
            """)
    MessageRow findVisible(@Param("recipientId") long recipientId, @Param("id") long id);

    @Select("""
            <script>
            SELECT COUNT(*) FROM user_message
            WHERE recipient_id = #{recipientId} AND deleted_at IS NULL
            <if test="status != null">AND read_at IS <if test="status == 'UNREAD'">NULL</if><if test="status == 'READ'">NOT NULL</if></if>
            </script>
            """)
    long count(@Param("recipientId") long recipientId, @Param("status") String status);

    @Select("""
            <script>
            SELECT id, recipient_id AS recipientId, event_type AS eventType, contest_id AS contestId,
                   title, summary, created_at AS createdAt, read_at AS readAt, target_path AS targetPath
            FROM user_message
            WHERE recipient_id = #{recipientId} AND deleted_at IS NULL
            <if test="status != null">AND read_at IS <if test="status == 'UNREAD'">NULL</if><if test="status == 'READ'">NOT NULL</if></if>
            ORDER BY created_at DESC, id DESC
            LIMIT #{offset}, #{pageSize}
            </script>
            """)
    List<MessageRow> page(@Param("recipientId") long recipientId, @Param("status") String status,
                          @Param("offset") long offset, @Param("pageSize") int pageSize);

    @Update("""
            UPDATE user_message SET read_at = CURRENT_TIMESTAMP(6)
            WHERE recipient_id = #{recipientId} AND id = #{id} AND deleted_at IS NULL AND read_at IS NULL
            """)
    int markRead(@Param("recipientId") long recipientId, @Param("id") long id);

    @Update("""
            UPDATE user_message SET deleted_at = CURRENT_TIMESTAMP(6)
            WHERE recipient_id = #{recipientId} AND id = #{id} AND deleted_at IS NULL
            """)
    int softDelete(@Param("recipientId") long recipientId, @Param("id") long id);

    record MessageRow(long id, long recipientId, String eventType, long contestId, String title,
                      String summary, String createdAt, String readAt, String targetPath) { }
}
