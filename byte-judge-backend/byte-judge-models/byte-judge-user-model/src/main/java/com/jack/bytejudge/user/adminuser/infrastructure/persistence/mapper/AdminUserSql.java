package com.jack.bytejudge.user.adminuser.infrastructure.persistence.mapper;

/** The shared read predicate: page rows and their count can never drift apart. */
final class AdminUserSql {
    private AdminUserSql() { }

    static final String FILTER = """
            <where>
              role = 'user'
              <if test="id != null"> AND id = #{id} </if>
              <if test="phoneDigits != null"> AND phone_digits = #{phoneDigits} </if>
              <if test="nicknamePattern != null"> AND nickname LIKE #{nicknamePattern} ESCAPE '!' </if>
              <if test="accountPattern != null"> AND account LIKE #{accountPattern} ESCAPE '!' </if>
              <if test="status != null"> AND status = #{status} </if>
            </where>
            """;

    static final String PAGE = "<script>"
            + "SELECT id, account, nickname, COALESCE(phone_digits, phone) AS phoneDigits, status, "
            + "created_at AS createdAt, updated_at AS updatedAt "
            + "FROM user_account " + FILTER
            + "ORDER BY created_at DESC, id DESC LIMIT #{limit} OFFSET #{offset}"
            + "</script>";

    static final String COUNT = "<script>"
            + "SELECT COUNT(*) FROM user_account " + FILTER
            + "</script>";
}
