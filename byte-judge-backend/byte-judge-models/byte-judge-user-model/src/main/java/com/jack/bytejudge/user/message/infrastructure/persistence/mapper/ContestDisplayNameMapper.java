package com.jack.bytejudge.user.message.infrastructure.persistence.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** Public display names only; no account, phone, role or status columns. */
@Mapper
public interface ContestDisplayNameMapper {
    @Select("""
            <script>
            SELECT id, nickname FROM user_account
            WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<NameRow> findByIds(@Param("ids") List<Long> ids);

    record NameRow(long id, String nickname) { }
}
