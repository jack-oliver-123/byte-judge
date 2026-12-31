package com.jack.bytejudge.user.auth.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.user.account.application.UserRegistrar;
import com.jack.bytejudge.user.account.domain.AccountConflictException;
import com.jack.bytejudge.user.account.domain.AccountRules;
import com.jack.bytejudge.user.auth.application.port.AuthAudit;
import com.jack.bytejudge.user.auth.application.port.SessionRevocation;
import com.jack.bytejudge.user.auth.domain.AlreadyAuthenticatedException;
import com.jack.bytejudge.user.auth.domain.NotAuthenticatedException;
import com.jack.bytejudge.user.auth.domain.RegisterRateLimitedException;
import com.jack.bytejudge.user.auth.domain.model.AuthAuditEntry;
import com.jack.bytejudge.user.auth.domain.model.AuthEvent;
import com.jack.bytejudge.user.auth.domain.model.AuthOutcome;
import com.jack.bytejudge.user.auth.interfaces.http.dto.LoginRequest;
import com.jack.bytejudge.user.auth.interfaces.http.dto.RegisterRequest;
import com.jack.bytejudge.user.auth.application.port.LoginAttemptLimiter;
import com.jack.bytejudge.user.auth.interfaces.http.vo.CsrfTokenView;
import com.jack.bytejudge.user.auth.interfaces.http.vo.IdentityView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfLogoutHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {
    private final AuthenticationManager authenticator;
    private final SecurityContextRepository securityContextRepository;
    private final AuthAudit audit;
    private final SessionRevocation revocations;
    private final ClientAddressResolver clientAddressResolver;
    private final UserRegistrar registrar;
    private final LoginAttemptLimiter registerAttempts;
    private final ChangeSessionIdAuthenticationStrategy sessionRotation = new ChangeSessionIdAuthenticationStrategy();
    private final CsrfAuthenticationStrategy csrfRotation;
    private final CsrfLogoutHandler csrfLogout;
    private final SecurityContextLogoutHandler sessionLogout = new SecurityContextLogoutHandler();

    public AuthController(AuthenticationManager authenticator, CsrfTokenRepository csrfTokenRepository,
                          SecurityContextRepository securityContextRepository, AuthAudit audit,
                          SessionRevocation revocations, ClientAddressResolver clientAddressResolver,
                          UserRegistrar registrar,
                          @Qualifier("registerAttemptLimiter") LoginAttemptLimiter registerAttempts) {
        this.authenticator = authenticator;
        this.securityContextRepository = securityContextRepository;
        this.audit = audit;
        this.revocations = revocations;
        this.clientAddressResolver = clientAddressResolver;
        this.registrar = registrar;
        this.registerAttempts = registerAttempts;
        this.csrfRotation = new CsrfAuthenticationStrategy(csrfTokenRepository);
        this.csrfRotation.setRequestHandler(new CsrfTokenRequestAttributeHandler());
        this.csrfLogout = new CsrfLogoutHandler(csrfTokenRepository);
    }

    @GetMapping("/api/v1/auth/csrf")
    ApiResponse<CsrfTokenView> csrf(CsrfToken token, HttpServletRequest request) {
        return ApiResponse.success(CsrfTokenView.of(token), RequestLogFilter.requestId(request));
    }

    @PostMapping(value = "/api/v1/auth/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Void> register(@RequestBody byte[] rawBody, HttpServletRequest request) {
        RegisterRequest body = RegisterRequest.parse(rawBody);
        String requestId = RequestLogFilter.requestId(request);
        String account = AccountRules.validateAccount(body.account());
        String source = clientAddressResolver.resolve(request);
        registerAttempts.blockedFor(account, source).ifPresent(retryAfter -> {
            throw new RegisterRateLimitedException(retryAfter);
        });
        try {
            registrar.register(account, body.password().toCharArray(), body.confirmation().toCharArray());
        } catch (AccountConflictException conflict) {
            registerAttempts.recordFailure(account, source).ifPresent(retryAfter -> {
                throw new RegisterRateLimitedException(retryAfter);
            });
            audit.record(new AuthAuditEntry(AuthEvent.REGISTER, AuthOutcome.REJECTED,
                    null, account, "CONFLICT", requestId));
            throw conflict;
        }
        audit.record(new AuthAuditEntry(AuthEvent.REGISTER, AuthOutcome.SUCCESS,
                null, account, null, requestId));
        return ApiResponse.success(null, requestId);
    }

    @PostMapping(value = "/api/v1/auth/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<IdentityView> login(@RequestBody byte[] rawBody, HttpServletRequest request,
                                    HttpServletResponse response) {
        LoginRequest body = LoginRequest.parse(rawBody);
        Authentication current = SecurityContextHolder.getContext().getAuthentication();
        if (current != null && current.isAuthenticated() && !(current instanceof AnonymousAuthenticationToken)) {
            throw new AlreadyAuthenticatedException();
        }
        var credentials = UsernamePasswordAuthenticationToken.unauthenticated(
                body.account(), body.password());
        credentials.setDetails(clientAddressResolver.resolve(request));
        Authentication authentication = authenticator.authenticate(credentials);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        sessionRotation.onAuthentication(authentication, request, response);
        csrfRotation.onAuthentication(authentication, request, response);
        securityContextRepository.saveContext(context, request, response);
        var identity = (SessionIdentity) authentication.getPrincipal();
        return ApiResponse.success(IdentityView.of(identity.userId(), identity.account(), identity.role()),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/api/v1/users/me")
    ApiResponse<IdentityView> me(@AuthenticationPrincipal SessionIdentity identity,
                                 HttpServletRequest request) {
        if (identity == null) {
            throw new NotAuthenticatedException();
        }
        return ApiResponse.success(IdentityView.of(identity.userId(), identity.account(), identity.role()),
                RequestLogFilter.requestId(request));
    }

    /** Minimal administrator-only identity check; it does not add user management operations. */
    @GetMapping("/api/v1/admin/users/me")
    ApiResponse<IdentityView> adminMe(@AuthenticationPrincipal SessionIdentity identity,
                                      HttpServletRequest request) {
        if (identity == null) {
            throw new NotAuthenticatedException();
        }
        return ApiResponse.success(IdentityView.of(identity.userId(), identity.account(), identity.role()),
                RequestLogFilter.requestId(request));
    }

    @PostMapping("/api/v1/auth/logout")
    ApiResponse<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        Authentication current = SecurityContextHolder.getContext().getAuthentication();
        if (current == null || current instanceof AnonymousAuthenticationToken || !current.isAuthenticated()) {
            throw new NotAuthenticatedException();
        }
        var identity = (SessionIdentity) current.getPrincipal();
        var session = request.getSession(false);
        if (session == null) {
            throw new NotAuthenticatedException();
        }
        // The durable tombstone is committed before success is acknowledged. If it cannot be
        // written, logout fails instead of leaving the browser believing the session is gone.
        revocations.revoke(session.getId());
        audit.record(new AuthAuditEntry(AuthEvent.LOGOUT, AuthOutcome.SUCCESS, identity.userId(),
                identity.account(), null, RequestLogFilter.requestId(request)));
        // Clear the CSRF token first, then invalidate the session: Spring Session expires the cookie on
        // invalidation, and only the current session id is revoked. Other independent sessions are
        // untouched because the account-wide authEpoch is not changed.
        csrfLogout.logout(request, response, current);
        sessionLogout.logout(request, response, current);
        return ApiResponse.success(null, RequestLogFilter.requestId(request));
    }
}
