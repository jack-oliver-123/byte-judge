package com.jack.bytejudge.user.config;

import com.jack.bytejudge.user.auth.application.IdentityRevalidator;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class MessageSecurityTest {
    @Configuration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class SecurityOnly {
        @Bean
        SecurityFilterChain filters(HttpSecurity http) throws Exception {
            var config = new WebSecurityConfiguration();
            return config.userSecurity(http, config.csrfTokenRepository(), config.securityContextRepository(),
                    mock(IdentityRevalidator.class), entry -> { });
        }
    }

    @Test
    void anonymousRequestsCannotReachTheInboxAndWritesRequireCsrf() throws Exception {
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.register(SecurityOnly.class);
            context.refresh();
            var filters = context.getBean("springSecurityFilterChain", Filter.class);
            for (String suffix : new String[]{"", "/unread-count", "/42"}) {
                var response = perform(filters, "GET", suffix);
                assertThat(response.getStatus()).as("anonymous GET /me/messages" + suffix).isEqualTo(401);
                assertThat(response.getContentAsString()).contains("40100");
            }
            assertThat(perform(filters, "POST", "/42/read").getContentAsString()).contains("40301");
            assertThat(perform(filters, "DELETE", "/42").getContentAsString()).contains("40301");
        }
    }

    private MockHttpServletResponse perform(Filter filters, String method, String suffix) throws Exception {
        SecurityContextHolder.clearContext();
        String path = "/api/v1/me/messages" + suffix;
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        if ("POST".equals(method) || "DELETE".equals(method)) {
            request.setParameter("_csrf", "test-token");
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(
                            new com.jack.bytejudge.common.core.security.SessionIdentity(41, "alice", "user", 0),
                            null, java.util.List.of(new SimpleGrantedAuthority("ROLE_user"))));
        }
        var response = new MockHttpServletResponse();
        filters.doFilter(request, response, (req, res) -> { });
        SecurityContextHolder.clearContext();
        return response;
    }
}
