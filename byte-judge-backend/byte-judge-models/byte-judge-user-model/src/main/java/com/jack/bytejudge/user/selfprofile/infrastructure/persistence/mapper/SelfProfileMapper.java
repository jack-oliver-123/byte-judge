package com.jack.bytejudge.user.selfprofile.infrastructure.persistence.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** Read and CAS-write SQL for the authenticated user's own profile. */
@Mapper
public interface SelfProfileMapper {

    @Select("""
            SELECT id, account, role, status, auth_epoch AS authEpoch, password_hash AS passwordHash,
                   nickname, bio, phone
            FROM user_account WHERE id = #{userId}
            """)
    SelfProfileRow find(@Param("userId") long userId);

    /** Advances authEpoch in the same statement: every previously issued session becomes stale. */
    @Update("""
            UPDATE user_account
            SET password_hash = #{passwordHash}, auth_epoch = auth_epoch + 1
            WHERE id = #{userId} AND auth_epoch = #{expectedEpoch} AND role = 'user' AND status = 'normal'
            """)
    int changePassword(@Param("userId") long userId, @Param("expectedEpoch") long expectedEpoch,
                       @Param("passwordHash") String passwordHash);

    @Update("""
            UPDATE user_account SET nickname = #{nickname}, bio = #{bio},
                   phone = #{phone}, phone_digits = #{phoneDigits}
            WHERE id = #{userId} AND role = 'user' AND status = 'normal'
            """)
    int updateProfile(@Param("userId") long userId, @Param("nickname") String nickname,
                      @Param("bio") String bio, @Param("phone") String phone,
                      @Param("phoneDigits") String phoneDigits);

    record SelfProfileRow(long id, String account, String role, String status, long authEpoch,
                          String passwordHash, String nickname, String bio, String phone) {
    }
}
