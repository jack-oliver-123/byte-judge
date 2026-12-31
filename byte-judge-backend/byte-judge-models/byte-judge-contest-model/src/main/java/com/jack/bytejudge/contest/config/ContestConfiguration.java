package com.jack.bytejudge.contest.config;

import com.baomidou.mybatisplus.core.incrementer.DefaultIdentifierGenerator;
import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.common.web.InternalCallGuard;
import com.jack.bytejudge.common.web.SecurityErrorWriter;
import com.jack.bytejudge.common.web.SessionConfiguration;
import com.jack.bytejudge.common.web.WebProtocolConfiguration;
import com.jack.bytejudge.contest.contest.application.ContestPlayService;
import com.jack.bytejudge.contest.contest.application.ContestService;
import com.jack.bytejudge.contest.contest.application.NotificationOutbox;
import com.jack.bytejudge.contest.contest.application.StandingsService;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository;
import com.jack.bytejudge.contest.contest.application.port.MessageDeliveryClient;
import com.jack.bytejudge.contest.contest.application.port.SubmissionServiceClient;
import com.jack.bytejudge.contest.contest.application.port.UserDirectoryClient;
import com.jack.bytejudge.contest.contest.infrastructure.client.HttpMessageDeliveryClient;
import com.jack.bytejudge.contest.contest.infrastructure.client.HttpSubmissionServiceClient;
import com.jack.bytejudge.contest.contest.infrastructure.client.HttpUserDirectoryClient;
import com.jack.bytejudge.contest.contest.infrastructure.client.ServiceUriResolver;
import com.jack.bytejudge.contest.contest.infrastructure.persistence.mapper.ContestMapper;
import com.jack.bytejudge.contest.contest.infrastructure.persistence.repository.MybatisContestRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;

/**
 * Contest-service assembly. The gateway revalidates protected contest paths at ingress while this
 * service also enforces authentication, CSRF, server-time and registration rules on direct calls.
 */
@Configuration(proxyBeanMethods = false)
@Import({SessionConfiguration.class, WebProtocolConfiguration.class})
@MapperScan(basePackageClasses = ContestMapper.class)
public class ContestConfiguration {

    @Bean
    SecurityFilterChain contestSecurity(HttpSecurity http, CsrfTokenRepository csrfTokens,
                                        SecurityContextRepository contexts) throws Exception {
        http.authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/internal/v1/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/contests", "/api/v1/contests/*",
                                "/api/v1/contests/*/standings").permitAll()
                        .requestMatchers("/api/v1/contests/**", "/api/v1/me/contests/**",
                                "/api/v1/admin/contests/**").authenticated()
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
    FilterRegistrationBean<OncePerRequestFilter> contestNoStoreFilter() {
        var bean = new FilterRegistrationBean<OncePerRequestFilter>(new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain chain) throws ServletException, IOException {
                String path = request.getRequestURI();
                if (path.startsWith("/api/v1/contests") || path.startsWith("/api/v1/me/contests")) {
                    response.setHeader("Cache-Control", "no-store");
                }
                chain.doFilter(request, response);
            }
        });
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
        return bean;
    }

    @Bean
    IdentifierGenerator contestIdentifiers(@Value("${byte-judge.contest.worker-id}") long workerId,
                                           @Value("${byte-judge.contest.datacenter-id}") long datacenterId) {
        return new DefaultIdentifierGenerator(workerId, datacenterId);
    }

    @Bean
    ContestRepository contestRepository(ContestMapper mapper, IdentifierGenerator identifiers) {
        return new MybatisContestRepository(mapper, identifiers);
    }

    @Bean
    InternalCallGuard contestFixtureGuard(
            @Value("${byte-judge.contest.fixture-credential}") String credential) {
        return new InternalCallGuard(java.util.Map.of("contest-fixture", credential));
    }

    @Bean
    InternalCallGuard contestSubmissionMaterialGuard(
            @Value("${byte-judge.contest.submission-material-credential}") String credential) {
        return new InternalCallGuard(java.util.Map.of("submission", credential));
    }

    @Bean
    MessageDeliveryClient messageDeliveryClient(
            org.springframework.cloud.client.loadbalancer.LoadBalancerClient loadBalancer,
            @Value("${byte-judge.contest.user-service-id:byte-judge-user-model}") String serviceId,
            @Value("${byte-judge.contest.user-base-url:}") String baseUrl,
            @Value("${byte-judge.internal.contest-credential}") String credential) {
        return new HttpMessageDeliveryClient(new ServiceUriResolver(loadBalancer, serviceId,
                baseUrl.isBlank() ? null : URI.create(baseUrl)),
                credential, Duration.ofSeconds(5));
    }

    @Bean
    UserDirectoryClient userDirectoryClient(
            org.springframework.cloud.client.loadbalancer.LoadBalancerClient loadBalancer,
            @Value("${byte-judge.contest.user-service-id:byte-judge-user-model}") String serviceId,
            @Value("${byte-judge.contest.user-base-url:}") String baseUrl,
            @Value("${byte-judge.internal.contest-credential}") String credential) {
        return new HttpUserDirectoryClient(new ServiceUriResolver(loadBalancer, serviceId,
                baseUrl.isBlank() ? null : URI.create(baseUrl)),
                credential, Duration.ofSeconds(3));
    }

    @Bean
    SubmissionServiceClient submissionServiceClient(
            org.springframework.cloud.client.loadbalancer.LoadBalancerClient loadBalancer,
            @Value("${byte-judge.contest.submission-service-id:byte-judge-submission-model}") String serviceId,
            @Value("${byte-judge.contest.submission-base-url:}") String baseUrl,
            @Value("${byte-judge.internal.contest-submission-credential}") String credential) {
        return new HttpSubmissionServiceClient(new ServiceUriResolver(loadBalancer, serviceId,
                baseUrl.isBlank() ? null : URI.create(baseUrl)),
                credential, Duration.ofSeconds(10));
    }

    @Bean
    NotificationOutbox notificationOutbox(ContestRepository repository,
                                         MessageDeliveryClient delivery) {
        return new NotificationOutbox(repository, delivery);
    }

    @Bean
    ContestService contestService(ContestRepository repository, NotificationOutbox outbox,
                                  StandingsService standings) {
        return new ContestService(repository, outbox, standings);
    }

    @Bean
    ContestPlayService contestPlayService(ContestRepository repository,
                                          SubmissionServiceClient submissions) {
        return new ContestPlayService(repository, submissions);
    }

    @Bean
    StandingsService standingsService(ContestRepository repository,
                                      SubmissionServiceClient submissions,
                                      UserDirectoryClient directory, NotificationOutbox outbox) {
        return new StandingsService(repository, submissions, directory, outbox);
    }
}
