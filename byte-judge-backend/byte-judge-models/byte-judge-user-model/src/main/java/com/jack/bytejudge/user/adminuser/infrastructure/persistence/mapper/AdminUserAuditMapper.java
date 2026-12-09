package com.jack.bytejudge.user.adminuser.infrastructure.persistence.mapper;

import com.jack.bytejudge.user.adminuser.domain.model.AdminUserAuditEntry;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AdminUserAuditMapper {
    /** occurredAt is database-generated UTC time; this table has no update or delete path. */
    @Insert("""
            INSERT INTO admin_user_audit (id, operatorId, targetId, event, outcome, reason, requestId)
            VALUES (#{id}, #{entry.operatorId}, #{entry.targetId}, #{event}, #{outcome},
                    #{entry.reason}, #{entry.requestId})
            """)
    int insert(@Param("id") long id, @Param("entry") AdminUserAuditEntry entry,
               @Param("event") String event, @Param("outcome") String outcome);
}
