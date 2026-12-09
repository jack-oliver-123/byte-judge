package com.jack.bytejudge.user.adminuser.config;

import com.baomidou.mybatisplus.core.incrementer.DefaultIdentifierGenerator;
import com.jack.bytejudge.user.adminuser.application.AdminUserService;
import com.jack.bytejudge.user.adminuser.application.port.AdminUserAudit;
import com.jack.bytejudge.user.adminuser.application.port.AdminUserRepository;
import com.jack.bytejudge.user.adminuser.infrastructure.persistence.mapper.AdminUserAuditMapper;
import com.jack.bytejudge.user.adminuser.infrastructure.persistence.mapper.AdminUserMapper;
import com.jack.bytejudge.user.adminuser.infrastructure.persistence.repository.MybatisAdminUserAudit;
import com.jack.bytejudge.user.adminuser.infrastructure.persistence.repository.MybatisAdminUserRepository;
import com.jack.bytejudge.user.auth.application.port.AuthAudit;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the management slice without changing the authentication service's own wiring. */
@Configuration(proxyBeanMethods = false)
@MapperScan(basePackageClasses = AdminUserMapper.class)
public class AdminUserConfiguration {

    @Bean
    AdminUserRepository adminUserRepository(AdminUserMapper mapper) {
        return new MybatisAdminUserRepository(mapper);
    }

    @Bean
    AdminUserAudit adminUserAudit(AdminUserAuditMapper mapper,
                                  @Value("${byte-judge.audit.worker-id}") long workerId,
                                  @Value("${byte-judge.audit.datacenter-id}") long datacenterId) {
        // Shares the deployment's snowflake identity space with the other user-owned audit tables.
        return new MybatisAdminUserAudit(mapper, new DefaultIdentifierGenerator(workerId, datacenterId));
    }

    @Bean
    AdminUserService adminUserService(AdminUserRepository users, AdminUserAudit audit,
                                      AuthAudit accessAudit) {
        return new AdminUserService(users, audit, accessAudit);
    }
}
