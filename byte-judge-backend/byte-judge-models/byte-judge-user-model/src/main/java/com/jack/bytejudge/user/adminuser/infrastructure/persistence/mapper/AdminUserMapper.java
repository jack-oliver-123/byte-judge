package com.jack.bytejudge.user.adminuser.infrastructure.persistence.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/** Read-side and conditional status-write SQL for ordinary-user management. */
@Mapper
public interface AdminUserMapper {

    @Select(AdminUserSql.PAGE)
    List<UserRow> findPage(@Param("id") Long id, @Param("phoneDigits") String phoneDigits,
                           @Param("nicknamePattern") String nicknamePattern,
                           @Param("accountPattern") String accountPattern,
                           @Param("status") String status,
                           @Param("offset") long offset, @Param("limit") int limit);

    @Select(AdminUserSql.COUNT)
    long count(@Param("id") Long id, @Param("phoneDigits") String phoneDigits,
               @Param("nicknamePattern") String nicknamePattern,
               @Param("accountPattern") String accountPattern,
               @Param("status") String status);

    @Select("""
            SELECT id, account, nickname, COALESCE(phone_digits, phone) AS phoneDigits, status,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM user_account WHERE id = #{id} AND role = 'user'
            """)
    UserRow findVisible(@Param("id") long id);

    @Select("SELECT id, phone FROM user_account WHERE id = #{id} AND role = 'user'")
    PhoneRow findPhone(@Param("id") long id);

    @Select("SELECT status FROM user_account WHERE id = #{id} AND role = 'user' FOR UPDATE")
    String lockStatus(@Param("id") long id);

    @Update("""
            UPDATE user_account SET status = 'disabled', auth_epoch = auth_epoch + 1
            WHERE id = #{id} AND role = 'user' AND status = 'normal'
            """)
    int disable(@Param("id") long id);

    @Update("""
            UPDATE user_account SET status = 'normal'
            WHERE id = #{id} AND role = 'user' AND status = 'disabled'
            """)
    int enable(@Param("id") long id);

    record UserRow(long id, String account, String nickname, String phoneDigits, String status,
                   LocalDateTime createdAt, LocalDateTime updatedAt) { }

    record PhoneRow(long id, String phone) { }
}
