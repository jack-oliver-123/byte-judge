package com.jack.bytejudge.user.selfprofile.config;

import com.jack.bytejudge.user.account.application.port.PasswordHasher;
import com.jack.bytejudge.user.auth.application.port.AuthAudit;
import com.jack.bytejudge.user.auth.application.port.PasswordMatcher;
import com.jack.bytejudge.user.selfprofile.application.SelfProfileService;
import com.jack.bytejudge.user.selfprofile.application.port.SelfProfileRepository;
import com.jack.bytejudge.user.selfprofile.infrastructure.persistence.mapper.SelfProfileMapper;
import com.jack.bytejudge.user.selfprofile.infrastructure.persistence.repository.MybatisSelfProfileRepository;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the own-profile slice over the same audit and password policies as authentication. */
@Configuration(proxyBeanMethods = false)
@MapperScan(basePackageClasses = SelfProfileMapper.class)
public class SelfProfileConfiguration {

    @Bean
    SelfProfileRepository selfProfileRepository(SelfProfileMapper mapper) {
        return new MybatisSelfProfileRepository(mapper);
    }

    @Bean
    SelfProfileService selfProfileService(SelfProfileRepository profiles, PasswordMatcher passwords,
                                          PasswordHasher hasher, AuthAudit audit) {
        return new SelfProfileService(profiles, passwords, hasher, audit);
    }
}
