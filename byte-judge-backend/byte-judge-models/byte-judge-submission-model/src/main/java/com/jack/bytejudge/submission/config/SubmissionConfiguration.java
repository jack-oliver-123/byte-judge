package com.jack.bytejudge.submission.config;

import com.baomidou.mybatisplus.core.incrementer.DefaultIdentifierGenerator;
import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.common.web.SecurityErrorWriter;
import com.jack.bytejudge.common.web.SessionConfiguration;
import com.jack.bytejudge.common.web.WebProtocolConfiguration;
import com.jack.bytejudge.submission.run.application.RunService;
import com.jack.bytejudge.submission.run.application.port.RunRepository;
import com.jack.bytejudge.submission.run.config.JudgeClientProperties;
import com.jack.bytejudge.submission.run.infrastructure.client.HttpJudgeRunClient;
import com.jack.bytejudge.submission.run.infrastructure.persistence.mapper.RunMapper;
import com.jack.bytejudge.submission.run.infrastructure.persistence.repository.MybatisRunRepository;
import com.jack.bytejudge.submission.submission.application.SubmissionExecutor;
import com.jack.bytejudge.submission.submission.application.SubmissionService;
import com.jack.bytejudge.submission.submission.application.port.JudgeSubmissionClient;
import com.jack.bytejudge.submission.submission.application.port.ProblemMaterialClient;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository;
import com.jack.bytejudge.submission.submission.config.ExecutionInfraProperties;
import com.jack.bytejudge.submission.submission.history.application.PracticeStatusService;
import com.jack.bytejudge.submission.submission.history.application.port.HistoricalProblemClient;
import com.jack.bytejudge.submission.submission.history.application.port.PracticeStatusRepository;
import com.jack.bytejudge.submission.submission.history.config.HistoryProperties;
import com.jack.bytejudge.submission.submission.history.infrastructure.client.HttpHistoricalProblemClient;
import com.jack.bytejudge.submission.submission.history.infrastructure.persistence.mapper.PracticeStatusMapper;
import com.jack.bytejudge.submission.submission.history.infrastructure.persistence.repository.MybatisPracticeStatusRepository;
import com.jack.bytejudge.submission.submission.history.interfaces.http.PracticeStatusGuard;
import com.jack.bytejudge.submission.submission.infrastructure.client.HttpJudgeSubmissionClient;
import com.jack.bytejudge.submission.submission.infrastructure.client.HttpProblemMaterialClient;
import com.jack.bytejudge.submission.submission.infrastructure.persistence.mapper.SubmissionMapper;
import com.jack.bytejudge.submission.submission.infrastructure.persistence.repository.MybatisSubmissionRepository;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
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
 * Submission-service assembly. The gateway revalidates /submissions and /runs at ingress, while
 * this service also owns authentication, CSRF and ownership enforcement on direct requests; the
 * shared BJSESSION carries the identity.
 */
@Configuration(proxyBeanMethods = false)
@Import({SessionConfiguration.class, WebProtocolConfiguration.class})
@EnableConfigurationProperties({JudgeClientProperties.class, ExecutionInfraProperties.class,
        HistoryProperties.class})
@MapperScan(basePackageClasses = {SubmissionMapper.class, RunMapper.class, PracticeStatusMapper.class})
public class SubmissionConfiguration {

    @Bean
    SecurityFilterChain submissionSecurity(HttpSecurity http, CsrfTokenRepository csrfTokens,
                                           SecurityContextRepository contexts) throws Exception {
        http.authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/internal/v1/**").permitAll()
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
                .csrf(csrf -> csrf.ignoringRequestMatchers("/internal/v1/**")
                        .csrfTokenRepository(csrfTokens)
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
    SubmissionRepository submissionRepository(SubmissionMapper mapper, IdentifierGenerator identifiers) {
        return new MybatisSubmissionRepository(mapper, identifiers);
    }

    @Bean
    ProblemMaterialClient problemMaterialClient(ExecutionInfraProperties properties) {
        return new HttpProblemMaterialClient(java.net.URI.create(properties.problemBaseUrl()),
                properties.materialServiceName(), properties.materialCredential(),
                java.time.Duration.ofSeconds(5));
    }

    @Bean
    JudgeSubmissionClient judgeSubmissionClient(ExecutionInfraProperties properties) {
        return new HttpJudgeSubmissionClient(java.net.URI.create(properties.judgeBaseUrl()
                        .replaceAll("/$", "") + "/internal/v1/executions"),
                properties.judgeServiceName(), properties.judgeCredential(),
                java.time.Duration.ofSeconds(5));
    }

    @Bean
    SubmissionExecutor submissionExecutor(SubmissionRepository submissions,
                                          ProblemMaterialClient materials,
                                          JudgeSubmissionClient judge) {
        return new SubmissionExecutor(submissions, materials, judge);
    }

    @Bean
    SubmissionService submissionService(SubmissionRepository submissions, SubmissionExecutor executor) {
        return new SubmissionService(submissions, executor);
    }

    @Bean
    RunRepository runRepository(RunMapper mapper, IdentifierGenerator identifiers) {
        return new MybatisRunRepository(mapper, identifiers);
    }

    @Bean
    RunService runService(RunRepository runs, JudgeClientProperties properties) {
        var endpoint = java.net.URI.create(properties.baseUrl().replaceAll("/$", "")
                + "/internal/v1/user-runs");
        var client = new HttpJudgeRunClient(endpoint, properties.serviceName(),
                properties.credential(), java.time.Duration.ofSeconds(5));
        return new RunService(runs, client, properties.environmentId(), properties.cpuTimeMs(),
                properties.wallTimeMs(), properties.memoryMiB());
    }

    @Bean
    PracticeStatusRepository practiceStatusRepository(PracticeStatusMapper mapper) {
        return new MybatisPracticeStatusRepository(mapper);
    }

    @Bean
    PracticeStatusService practiceStatusService(PracticeStatusRepository repository) {
        return new PracticeStatusService(repository);
    }

    @Bean
    PracticeStatusGuard practiceStatusGuard(HistoryProperties properties) {
        return new PracticeStatusGuard(properties.practiceServiceName(), properties.practiceCredential());
    }

    @Bean
    HistoricalProblemClient historicalProblemClient(ExecutionInfraProperties properties,
                                                    HistoryProperties history) {
        return new HttpHistoricalProblemClient(java.net.URI.create(properties.problemBaseUrl()),
                history.historicalServiceName(), history.historicalCredential(),
                java.time.Duration.ofSeconds(5));
    }

    @Bean
    com.jack.bytejudge.common.web.InternalCallGuard contestSubmissionGuard(
            @Value("${byte-judge.internal.contest-submission-credential}") String credential) {
        return new com.jack.bytejudge.common.web.InternalCallGuard(java.util.Map.of("contest", credential));
    }

    @Bean
    com.jack.bytejudge.submission.contest.application.port.ContestSubmissionRepository contestSubmissionRepository(
            SubmissionMapper mapper, IdentifierGenerator identifiers) {
        return new com.jack.bytejudge.submission.contest.infrastructure.persistence.repository
                .MybatisContestSubmissionRepository(mapper, identifiers);
    }

    @Bean
    com.jack.bytejudge.submission.contest.application.port.ContestMaterialClient contestMaterialClient(
            @Value("${byte-judge.contest.base-url:http://127.0.0.1:8084}") String baseUrl,
            @Value("${byte-judge.internal.submission-material-credential}") String credential) {
        return new com.jack.bytejudge.submission.contest.infrastructure.client.HttpContestMaterialClient(
                java.net.URI.create(baseUrl), credential, java.time.Duration.ofSeconds(5));
    }

    @Bean
    com.jack.bytejudge.submission.contest.application.ContestSubmissionService contestSubmissionService(
            com.jack.bytejudge.submission.contest.application.port.ContestSubmissionRepository repository,
            com.jack.bytejudge.submission.contest.application.port.ContestMaterialClient materials,
            JudgeSubmissionClient judge) {
        return new com.jack.bytejudge.submission.contest.application.ContestSubmissionService(
                repository, materials, judge);
    }
}
