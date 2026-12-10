package com.jack.bytejudge.submission.config;

import com.baomidou.mybatisplus.core.incrementer.DefaultIdentifierGenerator;
import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.common.web.SecurityErrorWriter;
import com.jack.bytejudge.common.web.SessionConfiguration;
import com.jack.bytejudge.common.web.WebProtocolConfiguration;
import com.jack.bytejudge.submission.run.application.RunService;
import com.jack.bytejudge.submission.run.application.port.RunRepository;
import com.jack.bytejudge.submission.run.infrastructure.persistence.mapper.RunMapper;
import com.jack.bytejudge.submission.run.infrastructure.persistence.repository.MybatisRunRepository;
import com.jack.bytejudge.submission.submission.application.SubmissionService;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository;
import com.jack.bytejudge.submission.submission.infrastructure.persistence.mapper.SubmissionMapper;
import com.jack.bytejudge.submission.submission.infrastructure.persistence.repository.MybatisSubmissionRepository;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

/**
 * Submission-service assembly. Gateway does not protect /submissions or /runs, so this service
 * owns authentication, CSRF and ownership enforcement; the shared BJSESSION carries the identity.
 */
@Configuration(proxyBeanMethods = false)
@Import({SessionConfiguration.class, WebProtocolConfiguration.class})
@MapperScan(basePackageClasses = {SubmissionMapper.class, RunMapper.class})
public class SubmissionConfiguration {

    @Bean
    SecurityFilterChain submissionSecurity(HttpSecurity http, CsrfTokenRepository csrfTokens,
                                           SecurityContextRepository contexts) throws Exception {
        http.authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/api/v1/submissions/**", "/api/v1/runs/**",
                                "/api/v1/me/statistics").authenticated()
                        .anyRequest().denyAll())
                .securityContext(context -> context.securityContextRepository(contexts))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(SecurityErrorWriter.authenticationEntryPoint())
                        .accessDeniedHandler(SecurityErrorWriter.accessDeniedHandler()))
                .requestCache(cache -> cache.disable())
                .formLogin(login -> login.disable())
                .httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokens)
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()));
        return http.build();
    }

    @Bean
    CsrfTokenRepository csrfTokenRepository() { return new HttpSessionCsrfTokenRepository(); }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    IdentifierGenerator submissionIdentifiers(@Value("${byte-judge.submission.worker-id}") long workerId,
                                              @Value("${byte-judge.submission.datacenter-id}") long datacenterId) {
        return new DefaultIdentifierGenerator(workerId, datacenterId);
    }

    @Bean
    SubmissionRepository submissionRepository(SubmissionMapper mapper) {
        return new MybatisSubmissionRepository(mapper);
    }

    @Bean
    SubmissionService submissionService(SubmissionRepository submissions) {
        return new SubmissionService(submissions);
    }

    @Bean
    RunRepository runRepository(RunMapper mapper) {
        return new MybatisRunRepository(mapper);
    }

    @Bean
    RunService runService(RunRepository runs) {
        return new RunService(runs);
    }
}
