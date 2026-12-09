package com.jack.bytejudge.user.adminuser.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.user.adminuser.application.port.AdminUserAudit;
import com.jack.bytejudge.user.adminuser.domain.model.AdminUserAuditEntry;
import com.jack.bytejudge.user.adminuser.infrastructure.persistence.mapper.AdminUserAuditMapper;

public final class MybatisAdminUserAudit implements AdminUserAudit {
    private final AdminUserAuditMapper mapper;
    private final IdentifierGenerator identifiers;

    public MybatisAdminUserAudit(AdminUserAuditMapper mapper, IdentifierGenerator identifiers) {
        this.mapper = mapper;
        this.identifiers = identifiers;
    }

    @Override
    public void record(AdminUserAuditEntry entry) {
        mapper.insert(identifiers.nextId(entry).longValue(), entry, entry.event().name(),
                entry.outcome().name());
    }
}
