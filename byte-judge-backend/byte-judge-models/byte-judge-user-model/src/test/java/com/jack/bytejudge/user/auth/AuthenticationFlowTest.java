package com.jack.bytejudge.user.auth;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.net.ServerSocket;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class AuthenticationFlowTest {
    private static final JsonMapper JSON = AuthenticationFlowSupport.JSON;
    private static AuthenticationFlowSupport system;

    @org.junit.jupiter.api.BeforeAll
    static void startSystem() throws Exception {
        system = new AuthenticationFlowSupport();
        system.start();
    }

    @org.junit.jupiter.api.AfterAll
    static void stopSystem() throws Exception {
        if (system != null) {
            system.close();
        }
    }

    @Test
    void anonymousBrowserObtainsCsrfTokenAndProtectedSessionCookieThroughGateway() throws Exception {
        var browser = system.newBrowser();
        var csrf = system.csrf(browser);
        assertBasicContract(csrf.response, "/api/v1/auth/csrf");

        var body = JSON.readTree(csrf.response.body());
        assertThat(body.path("code").asInt(-1)).isZero();
        assertThat(body.path("data").path("headerName").asText()).isEqualTo("X-CSRF-TOKEN");
        assertThat(body.path("data").path("token").asText()).isNotBlank();
        assertSessionCookie(csrf.response, browser);
    }

    @Test
    void administratorLogsInThroughGatewayAndSessionIdRotates() throws Exception {
        var browser = system.newBrowser();
        var preLogin = system.csrf(browser);
        String anonymousSession = sessionCookieValue(browser);

        var login = system.login(browser, preLogin, system.administrator);

        assertThat(login.response.statusCode()).as("login response: %s", login.response.body()).isEqualTo(200);
        var body = JSON.readTree(login.response.body());
        assertThat(body.path("code").asInt(-1)).isZero();
        assertThat(body.path("data").path("userId").asText()).matches("\\d+");
        assertThat(body.path("data").path("account").asText()).isEqualTo("http_admin");
        assertThat(body.path("data").path("role").asText()).isEqualTo("admin");
        assertBasicContract(login.response, "/api/v1/auth/login");
        assertSessionCookie(login.response, browser);
        assertThat(sessionCookieValue(browser)).isNotEqualTo(anonymousSession)
                .as("login must rotate the session identifier");

        var identity = system.get(browser, "/api/v1/users/me");
        assertThat(identity.statusCode()).as(identity.body()).isEqualTo(200);
        var identityBody = JSON.readTree(identity.body());
        assertThat(identityBody.path("code").asInt(-1)).isZero();
        assertThat(identityBody.path("data").path("account").asText()).isEqualTo("http_admin");
        assertThat(identityBody.path("data").path("role").asText()).isEqualTo("admin");
        assertThat(identityBody.path("data").size()).as("identity must expose only the safe whitelist").isEqualTo(3);
        assertThat(identity.body()).doesNotContain("password");

        var preLoginBrowser = system.browserWithSession(anonymousSession);
        var stale = system.getNoWait(preLoginBrowser, "/api/v1/users/me");
        assertThat(stale.statusCode()).as("the pre-login session id must not carry the logged-in identity")
                .isEqualTo(401);
    }

    @Test
    void logoutEndsOnlyTheCurrentSessionAndClearsItsCredentials() throws Exception {
        var first = system.newBrowser();
        assertThat(system.login(first, system.csrf(first), system.administrator).response.statusCode()).isEqualTo(200);
        var second = system.newBrowser();
        assertThat(system.login(second, system.csrf(second), system.administrator).response.statusCode()).isEqualTo(200);

        String revokedSession = sessionCookieValue(first);
        var token = system.csrf(first);
        var logout = system.logout(first, token);

        assertThat(logout.statusCode()).as(logout.body()).isEqualTo(200);
        var body = JSON.readTree(logout.body());
        assertThat(body.path("code").asInt(-1)).isZero();
        assertThat(body.path("data").isNull()).as("logout returns no data").isTrue();
        assertBasicContract(logout, "/api/v1/auth/logout");
        var sessionCookies = logout.headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("BJSESSION=")).toList();
        assertThat(sessionCookies).as("logout must expire the session cookie exactly once").hasSize(1);
        assertThat(sessionCookies.getFirst().toLowerCase(Locale.ROOT))
                .contains("max-age=0", "path=/", "httponly");
        assertThat(first.hasCookie("BJSESSION")).isFalse();

        var staleIdentity = system.getNoWait(system.browserWithSession(revokedSession), "/api/v1/users/me");
        assertThat(staleIdentity.statusCode()).as("the revoked cookie must not reach the identity").isEqualTo(401);

        var survivingIdentity = system.get(second, "/api/v1/users/me");
        assertThat(survivingIdentity.statusCode()).as("logout revokes only the current session").isEqualTo(200);
        assertThat(JSON.readTree(survivingIdentity.body()).path("data").path("account").asText())
                .isEqualTo(system.administrator.account());

        var replayedToken = system.logout(system.browserWithSession(revokedSession), token);
        assertThat(replayedToken.statusCode()).as("the pre-logout CSRF token must be cleared").isEqualTo(403);
        assertThat(JSON.readTree(replayedToken.body()).path("code").asInt(-1)).isEqualTo(40301);

        // A fresh token for the now-anonymous browser allows a legitimate login again.
        var relogin = system.login(first, system.csrf(first), system.administrator);
        assertThat(relogin.response.statusCode()).as(relogin.response.body()).isEqualTo(200);
    }

    @Test
    void ordinaryUserSignsInWithTheRoleStoredInTheDatabase() throws Exception {
        var browser = system.newBrowser();
        var login = system.login(browser, system.csrf(browser), system.ordinaryUser);

        assertThat(login.response.statusCode()).as(login.response.body()).isEqualTo(200);
        var data = JSON.readTree(login.response.body()).path("data");
        assertThat(data.path("account").asText()).isEqualTo(system.ordinaryUser.account());
        assertThat(data.path("role").asText()).as("the role comes from the database").isEqualTo("user");

        var identity = system.get(browser, "/api/v1/users/me");
        assertThat(identity.statusCode()).as(identity.body()).isEqualTo(200);
        assertThat(JSON.readTree(identity.body()).path("data").path("role").asText()).isEqualTo("user");
    }

    @Test
    void disabledAccountIsRejectedOnlyAfterItsPasswordVerifies() throws Exception {
        var browser = system.newBrowser();
        var rejected = system.login(browser, system.csrf(browser), system.disabledUser);

        assertThat(rejected.response.statusCode()).as(rejected.response.body()).isEqualTo(403);
        assertThat(JSON.readTree(rejected.response.body()).path("code").asInt(-1)).isEqualTo(40302);
        assertThat(system.getNoWait(browser, "/api/v1/users/me").statusCode()).isEqualTo(401);

        var wrongPasswordBrowser = system.newBrowser();
        var wrongPassword = system.login(wrongPasswordBrowser, system.csrf(wrongPasswordBrowser),
                new AuthenticationFlowSupport.FixtureUser(system.disabledUser.account(), "wrong-" + UUID.randomUUID(),
                        system.disabledUser.role(), system.disabledUser.status()));
        assertThat(wrongPassword.response.statusCode()).as("a disabled account must not reveal its state")
                .isEqualTo(401);
    }

    @Test
    void nonexistentAccountAndWrongPasswordProduceTheSameRejection() throws Exception {
        var wrongPasswordBrowser = system.newBrowser();
        var wrongPassword = system.login(wrongPasswordBrowser, system.csrf(wrongPasswordBrowser),
                new AuthenticationFlowSupport.FixtureUser(system.administrator.account(),
                        "wrong-" + UUID.randomUUID(), "admin", "normal"));
        var unknownBrowser = system.newBrowser();
        var unknown = system.login(unknownBrowser, system.csrf(unknownBrowser),
                new AuthenticationFlowSupport.FixtureUser("no_such_account", system.administrator.password(),
                        "user", "normal"));

        assertThat(wrongPassword.response.statusCode()).isEqualTo(401);
        assertThat(unknown.response.statusCode()).isEqualTo(401);
        var wrongBody = JSON.readTree(wrongPassword.response.body());
        var unknownBody = JSON.readTree(unknown.response.body());
        assertThat(wrongBody.path("code").asInt(-1)).isEqualTo(40101);
        assertThat(unknownBody.path("code").asInt(-1)).isEqualTo(40101);
        assertThat(wrongBody.path("message").asText())
                .as("the rejection must not distinguish the two failure causes")
                .isEqualTo(unknownBody.path("message").asText());
        assertThat(wrongBody.path("data").isNull()).isTrue();
        assertThat(wrongPasswordBrowser.hasCookie("BJSESSION")).isTrue();
        assertThat(system.getNoWait(wrongPasswordBrowser, "/api/v1/users/me").statusCode()).isEqualTo(401);
    }

    @Test
    void alreadyAuthenticatedBrowserMustLogOutBeforeSigningInAgain() throws Exception {
        var browser = system.newBrowser();
        assertThat(system.login(browser, system.csrf(browser), system.administrator).response.statusCode())
                .isEqualTo(200);

        var secondLogin = system.login(browser, system.csrf(browser), system.ordinaryUser);

        assertThat(secondLogin.response.statusCode()).as(secondLogin.response.body()).isEqualTo(409);
        assertThat(JSON.readTree(secondLogin.response.body()).path("code").asInt(-1)).isEqualTo(40900);
        assertThat(JSON.readTree(system.get(browser, "/api/v1/users/me").body()).path("data").path("account").asText())
                .isEqualTo(system.administrator.account());
    }

    @Test
    void anonymousOrCsrfUnprotectedCallsAreRejectedWithUnifiedErrors() throws Exception {
        var anonymousIdentity = system.getNoWait(system.newBrowser(), "/api/v1/users/me");
        assertThat(anonymousIdentity.statusCode()).isEqualTo(401);
        assertThat(JSON.readTree(anonymousIdentity.body()).path("code").asInt(-1)).isEqualTo(40100);
        assertBasicContract(anonymousIdentity, "/api/v1/users/me");

        var browser = system.newBrowser();
        var token = system.csrf(browser);
        var missingCsrf = system.post(browser, "/api/v1/auth/login", "application/json", null, null,
                system.loginBody(system.administrator));
        assertThat(missingCsrf.statusCode()).as(missingCsrf.body()).isEqualTo(403);
        assertThat(JSON.readTree(missingCsrf.body()).path("code").asInt(-1)).isEqualTo(40301);
        assertBasicContract(missingCsrf, "/api/v1/auth/login");

        var wrongCsrf = system.post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), "invalid-" + UUID.randomUUID(), system.loginBody(system.administrator));
        assertThat(wrongCsrf.statusCode()).as(wrongCsrf.body()).isEqualTo(403);
        assertThat(JSON.readTree(wrongCsrf.body()).path("code").asInt(-1)).isEqualTo(40301);

        var anonymousLogout = system.post(browser, "/api/v1/auth/logout", null,
                token.headerName(), token.token(), "");
        assertThat(anonymousLogout.statusCode()).as(anonymousLogout.body()).isEqualTo(401);
        assertThat(JSON.readTree(anonymousLogout.body()).path("code").asInt(-1)).isEqualTo(40100);
    }

    @Test
    void malformedOrUnsupportedLoginRequestsAreRejectedAtTheProtocolBoundary() throws Exception {
        var browser = system.newBrowser();
        var token = system.csrf(browser);

        assertLoginError(system.post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), token.token(), "{\"account\":\"http_admin\"}"), 400, 40000, browser);
        assertLoginError(system.post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), token.token(), system.loginBody(system.administrator, "{\"role\":\"admin\"}")),
                400, 40000, browser);
        assertLoginError(system.post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), token.token(), "{\"account\":\"http_admin\",\"account\":\"http_admin\","
                        + "\"password\":\"" + system.administrator.password() + "\"}"), 400, 40000, browser);
        assertLoginError(system.post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), token.token(), "{\"account\":12345,\"password\":\""
                        + system.administrator.password() + "\"}"), 400, 40000, browser);
        assertLoginError(system.post(browser, "/api/v1/auth/login", "application/json",
                token.headerName(), token.token(), system.loginBody(system.administrator) + "{}"),
                400, 40000, browser);
        assertLoginError(system.login(browser, token, new AuthenticationFlowSupport.FixtureUser("ab",
                system.administrator.password(), "user", "normal")).response, 400, 40000, browser);
        assertLoginError(system.login(browser, token, new AuthenticationFlowSupport.FixtureUser("http_admin",
                "short", "admin", "normal")).response, 400, 40000, browser);
        assertLoginError(system.post(browser, "/api/v1/auth/login", "text/plain",
                token.headerName(), token.token(), system.loginBody(system.administrator)),
                415, 41500, browser);
        assertLoginError(system.get(browser, "/api/v1/auth/login"), 405, 40500, browser);
        assertLoginError(system.get(browser, "/api/v1/auth/unknown"), 404, 40400, browser);
    }

    @Test
    void requestLogCarriesTheCorrelationIdAndNoCredentials() throws Exception {
        var browser = system.newBrowser();
        var login = system.login(browser, system.csrf(browser), system.administrator);
        assertThat(login.response.statusCode()).isEqualTo(200);

        String requestId = login.response.headers().firstValue("X-Request-ID").orElseThrow();
        assertThat(JSON.readTree(login.response.body()).path("requestId").asText())
                .as("the body and header share one correlation id")
                .isEqualTo(requestId);
        assertThat(requestId).matches("[A-Za-z0-9_-]{1,64}");

        system.awaitUserLog("requestId=" + requestId);
        var userLog = system.userLog();
        assertThat(userLog).contains("method=POST");
        assertThat(userLog).as("request logs never contain credentials").doesNotContain(
                system.administrator.password(), system.ordinaryUser.password());

        var protectedResponse = system.get(browser, "/api/v1/admin/users/me");
        String protectedRequestId = protectedResponse.headers().firstValue("X-Request-ID").orElseThrow();
        assertThat(protectedResponse.statusCode()).isEqualTo(200);
        system.awaitUserApplicationLog("requestId=" + protectedRequestId);
        system.awaitGatewayApplicationLog("requestId=" + protectedRequestId);
        String csrfToken = system.csrf(browser).token();
        for (Path log : List.of(system.userConsoleLog(), system.userApplicationLog(),
                system.gatewayApplicationLog())) {
            assertThat(Files.readString(log, StandardCharsets.UTF_8))
                    .as("internal verification must not log secrets: " + log)
                    .doesNotContain(system.internalCredential, sessionCookieValue(browser),
                            csrfToken, system.administrator.password());
        }
    }

    @Test
    void requiredNacosConfigurationControlsIngressAndStructuredLogs() throws Exception {
        String clientSupplied = "client-" + UUID.randomUUID();
        var response = system.getWithHeaders(system.newBrowser(), "/api/v1/auth/csrf",
                Map.of("X-Request-ID", clientSupplied));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        String requestId = response.headers().firstValue("X-Request-ID").orElseThrow();

        assertThat(requestId).as("the ingress service must not trust a client-supplied correlation id")
                .isNotEqualTo(clientSupplied).matches("[A-Za-z0-9_-]{1,64}");
        system.awaitUserApplicationLog("requestId=" + requestId);
        // These client-side lines can only come from the imported Nacos documents. A server-side
        // console, or the fact that Nacos is running, is not accepted as evidence.
        system.awaitGatewayApplicationLog("request correlation configured ingress=true");
        system.awaitUserApplicationLog("request correlation configured ingress=false");
        system.awaitGatewayApplicationLog("[service=gateway]");
        system.awaitUserApplicationLog("[service=user]");

        String upstreamId = "upstream-" + UUID.randomUUID();
        var direct = system.directGet(system.newBrowser(), "/api/v1/auth/csrf",
                Map.of("X-Request-ID", upstreamId));
        assertThat(direct.headers().firstValue("X-Request-ID"))
                .as("the non-ingress service accepts one well-formed upstream correlation id")
                .contains(upstreamId);
    }

    @Test
    void concurrentRequestsKeepTheirOwnCorrelationId() throws Exception {
        int count = 8;
        var start = new java.util.concurrent.CountDownLatch(1);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(count);
        try {
            var futures = new ArrayList<java.util.concurrent.Future<ConcurrentProbe>>();
            for (int index = 0; index < count; index++) {
                String path = "/api/v1/auth/concurrent-" + UUID.randomUUID();
                futures.add(executor.submit(() -> {
                    start.await();
                    var response = system.getWithHeaders(system.newBrowser(), path, Map.of());
                    return new ConcurrentProbe(path, response.headers().firstValue("X-Request-ID").orElseThrow(),
                            response.statusCode());
                }));
            }
            start.countDown();
            var probes = new ArrayList<ConcurrentProbe>();
            for (var future : futures) {
                probes.add(future.get(30, TimeUnit.SECONDS));
            }
            assertThat(probes).extracting(ConcurrentProbe::requestId).doesNotHaveDuplicates();

            for (var probe : probes) {
                system.awaitUserApplicationLog("requestId=" + probe.requestId());
            }
            for (var probe : probes) {
                system.awaitUserApplicationLog("completedRequestId=" + probe.requestId());
                assertThat(probe.status()).isEqualTo(404);
            }
            var lines = Files.readAllLines(system.userApplicationLog(), StandardCharsets.UTF_8);
            var gatewayLines = Files.readAllLines(system.gatewayApplicationLog(), StandardCharsets.UTF_8);
            for (var probe : probes) {
                for (var serviceLines : List.of(lines, gatewayLines)) {
                    assertThat(serviceLines.stream().filter(line -> line.contains("http requestId=" + probe.requestId())
                                    && line.contains("path=" + probe.path())).toList())
                            .as("MDC and response ID agree for the same real request in both services")
                            .singleElement().asString().contains("[requestId=" + probe.requestId() + "]");
                }
                assertThat(lines.stream().filter(line -> line.contains("completedRequestId=" + probe.requestId()))
                        .toList()).as("MDC is cleared after the real servlet filter chain")
                        .singleElement().asString().contains("[requestId=none]", "remainingMdc=empty");
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void missingRequiredNacosConfigurationStopsStartupWithoutInsecureDefaults() throws Exception {
        system.removeUserConfig();
        try {
            var result = system.startProbe(Map.of(), Duration.ofSeconds(60));
            assertThat(result.exitCode()).as(result.output()).isNotZero();
            assertThat(result.output())
                    .as("the missing required value must be named, and no insecure default may be used")
                    .contains("byte-judge.web.ingress")
                    .doesNotContain("Started UserApplication");
        } finally {
            system.restoreUserConfig();
        }
    }

    @Test
    void unreachableNacosStopsStartupInsteadOfSilentlyUsingDefaults() throws Exception {
        int closedPort;
        try (var socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        var result = system.startProbe(Map.of(
                "NACOS_SERVER_ADDR", "127.0.0.1:" + closedPort,
                "SPRING_CLOUD_NACOS_CONFIG_TIMEOUT", "1000"), Duration.ofSeconds(60));
        assertThat(result.exitCode()).as(result.output()).isNotZero();
        assertThat(result.output()).contains("byte-judge.web.ingress")
                .doesNotContain("Started UserApplication");
    }

    private record ConcurrentProbe(String path, String requestId, int status) { }

    @Test
    void administratorQueriesOnlyTheSafeIdentityAtTheMinimalAdminEntry() throws Exception {
        var browser = system.newBrowser();
        assertThat(system.login(browser, system.csrf(browser), system.administrator).response.statusCode())
                .isEqualTo(200);

        var response = system.get(browser, "/api/v1/admin/users/me");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        var body = JSON.readTree(response.body());
        assertThat(body.path("code").asInt(-1)).isZero();
        var data = body.path("data");
        assertThat(data.path("account").asText()).isEqualTo("http_admin");
        assertThat(data.path("role").asText()).isEqualTo("admin");
        assertThat(data.size()).as("the admin identity exposes only the safe whitelist").isEqualTo(3);
        assertBasicContract(response, "/api/v1/admin/users/me");
        assertThat(response.body()).doesNotContain("password", "authEpoch", "auth_epoch", "status");
    }

    @Test
    void roleMatrixProtectsTheAdministrativeIdentityThroughGateway() throws Exception {
        var anonymous = system.newBrowser();
        assertThat(system.getNoWait(anonymous, "/api/v1/users/me").statusCode()).isEqualTo(401);
        var anonymousAdmin = system.getNoWait(system.newBrowser(), "/api/v1/admin/users/me");
        assertThat(anonymousAdmin.statusCode()).as(anonymousAdmin.body()).isEqualTo(401);
        assertThat(JSON.readTree(anonymousAdmin.body()).path("code").asInt(-1)).isEqualTo(40100);
        assertBasicContract(anonymousAdmin, "/api/v1/admin/users/me");

        var ordinary = system.newBrowser();
        assertThat(system.login(ordinary, system.csrf(ordinary), system.ordinaryUser).response.statusCode())
                .isEqualTo(200);
        assertThat(system.get(ordinary, "/api/v1/users/me").statusCode()).isEqualTo(200);
        var forbidden = system.getNoWait(ordinary, "/api/v1/admin/users/me");
        assertThat(forbidden.statusCode()).as(forbidden.body()).isEqualTo(403);
        assertThat(JSON.readTree(forbidden.body()).path("code").asInt(-1)).isEqualTo(40300);
        assertThat(JSON.readTree(forbidden.body()).path("data").isNull()).isTrue();
        assertBasicContract(forbidden, "/api/v1/admin/users/me");

        var administrator = system.newBrowser();
        assertThat(system.login(administrator, system.csrf(administrator), system.administrator).response
                .statusCode()).isEqualTo(200);
        assertThat(system.get(administrator, "/api/v1/admin/users/me").statusCode()).isEqualTo(200);
    }

    @Test
    void forgedIdentityInternalAndForwardingHeadersNeverGrantAdministrativeAccess() throws Exception {
        var forged = new java.util.LinkedHashMap<String, String>();
        forged.put("X-User-Id", "1");
        forged.put("X-User-Account", "http_admin");
        forged.put("X-User-Role", "admin");
        forged.put("X-Internal-Service", "gateway");
        forged.put("X-Internal-Credential", system.internalCredential);
        forged.put("Forwarded", "for=203.0.113.7");
        forged.put("X-Forwarded-For", "203.0.113.7");
        forged.put("X-Forwarded-Proto", "https");

        var anonymous = system.getWithHeaders(system.newBrowser(), "/api/v1/admin/users/me", forged);
        assertThat(anonymous.statusCode()).as(anonymous.body()).isEqualTo(401);

        var ordinary = system.newBrowser();
        assertThat(system.login(ordinary, system.csrf(ordinary), system.ordinaryUser).response.statusCode())
                .isEqualTo(200);
        var denied = system.getWithHeaders(ordinary, "/api/v1/admin/users/me", forged);
        assertThat(denied.statusCode()).as(denied.body()).isEqualTo(403);
        assertThat(JSON.readTree(denied.body()).path("code").asInt(-1)).isEqualTo(40300);

        var ownIdentity = system.getWithHeaders(ordinary, "/api/v1/users/me", forged);
        assertThat(ownIdentity.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(ownIdentity.body()).path("data").path("role").asText())
                .as("forged headers must not replace the authenticated role").isEqualTo("user");
    }

    @Test
    void changedStatusAndEpochRejectTheNextProtectedRequestAndDoNotReviveSessions() throws Exception {
        var disabledLater = system.uniqueFixtureUser("sts", "user", "normal");
        var browser = system.newBrowser();
        assertThat(system.login(browser, system.csrf(browser), disabledLater).response.statusCode()).isEqualTo(200);
        assertThat(system.get(browser, "/api/v1/users/me").statusCode()).isEqualTo(200);

        system.setStatus(disabledLater.account(), "disabled");
        var rejected = system.getNoWait(browser, "/api/v1/users/me");
        assertThat(rejected.statusCode()).as("disabled status takes effect on the next protected request")
                .isEqualTo(401);
        assertThat(JSON.readTree(rejected.body()).path("code").asInt(-1)).isEqualTo(40100);

        system.setStatus(disabledLater.account(), "normal");
        assertThat(system.getNoWait(browser, "/api/v1/users/me").statusCode())
                .as("re-enabling cannot revive the already invalidated session").isEqualTo(401);

        var epochChanged = system.uniqueFixtureUser("epo", "user", "normal");
        var second = system.newBrowser();
        assertThat(system.login(second, system.csrf(second), epochChanged).response.statusCode()).isEqualTo(200);
        assertThat(system.get(second, "/api/v1/users/me").statusCode()).isEqualTo(200);
        system.bumpAuthEpoch(epochChanged.account());
        var stale = system.getNoWait(second, "/api/v1/users/me");
        assertThat(stale.statusCode()).as("an authEpoch change rejects the stale identity").isEqualTo(401);

        assertThat(system.login(second, system.csrf(second), epochChanged).response.statusCode())
                .as("a fresh login uses the new authoritative epoch").isEqualTo(200);
        assertThat(system.get(second, "/api/v1/users/me").statusCode()).isEqualTo(200);
    }

    @Test
    void directUserServiceDoesNotBypassSessionRoleOrCsrfChecks() throws Exception {
        var ordinary = system.newBrowser();
        assertThat(system.login(ordinary, system.csrf(ordinary), system.ordinaryUser).response.statusCode())
                .isEqualTo(200);

        var directAdmin = system.directGet(ordinary, "/api/v1/admin/users/me", Map.of());
        assertThat(directAdmin.statusCode()).as("the user service independently enforces the role")
                .isEqualTo(403);
        assertThat(system.directGet(ordinary, "/api/v1/users/me", Map.of()).statusCode()).isEqualTo(200);

        var forged = Map.of("X-User-Id", "1", "X-User-Account", "http_admin", "X-User-Role", "admin",
                "X-Internal-Credential", system.internalCredential);
        assertThat(system.directGet(system.newBrowser(), "/api/v1/admin/users/me", forged).statusCode())
                .as("identity headers never replace a session").isEqualTo(401);

        var noCsrf = system.directPost(ordinary, "/api/v1/auth/logout",
                Map.of("Content-Type", "application/json"), "");
        assertThat(noCsrf.statusCode()).as("CSRF is enforced at the owner, not only at the gateway")
                .isEqualTo(403);
        assertThat(JSON.readTree(noCsrf.body()).path("code").asInt(-1)).isEqualTo(40301);

        var administrator = system.newBrowser();
        assertThat(system.login(administrator, system.csrf(administrator), system.administrator).response
                .statusCode()).isEqualTo(200);
        assertThat(system.directGet(administrator, "/api/v1/admin/users/me", Map.of()).statusCode()).isEqualTo(200);
    }

    @Test
    void directUserServiceRevalidatesDisabledAccountsAndEpochWithoutGatewayHelp() throws Exception {
        var disabledLater = system.uniqueFixtureUser("dirst", "user", "normal");
        var browser = system.newBrowser();
        assertThat(system.login(browser, system.csrf(browser), disabledLater).response.statusCode()).isEqualTo(200);
        assertThat(system.directGet(browser, "/api/v1/users/me", Map.of()).statusCode()).isEqualTo(200);
        system.setStatus(disabledLater.account(), "disabled");
        assertThat(system.directGet(browser, "/api/v1/users/me", Map.of()).statusCode())
                .as("the owner checks disabled status on the next direct request").isEqualTo(401);
        system.setStatus(disabledLater.account(), "normal");
        assertThat(system.directGet(browser, "/api/v1/users/me", Map.of()).statusCode())
                .as("restoring status cannot revive the invalidated direct session").isEqualTo(401);

        var changedEpoch = system.uniqueFixtureUser("direp", "admin", "normal");
        var administrator = system.newBrowser();
        assertThat(system.login(administrator, system.csrf(administrator), changedEpoch).response.statusCode())
                .isEqualTo(200);
        system.bumpAuthEpoch(changedEpoch.account());
        assertThat(system.directGet(administrator, "/api/v1/admin/users/me", Map.of()).statusCode())
                .as("the owner independently rejects an old authEpoch").isEqualTo(401);
    }

    @Test
    void encodedProtectedPathsCannotBypassLiveStateChecks() throws Exception {
        for (String path : List.of("/api/v1/%61dmin/users/me", "/api/v1/users/%6de")) {
            var account = system.uniqueFixtureUser("enc", "admin", "normal");
            var directBrowser = system.newBrowser();
            var gatewayBrowser = system.newBrowser();
            assertThat(system.login(directBrowser, system.csrf(directBrowser), account).response.statusCode())
                    .isEqualTo(200);
            assertThat(system.login(gatewayBrowser, system.csrf(gatewayBrowser), account).response.statusCode())
                    .isEqualTo(200);
            assertThat(system.directGet(directBrowser, path, Map.of()).statusCode())
                    .as("the encoded alias reaches the same authenticated endpoint: " + path).isEqualTo(200);
            system.setStatus(account.account(), "disabled");
            assertThat(system.directGet(directBrowser, path, Map.of()).statusCode())
                    .as("encoded aliases must revalidate the direct session: " + path).isEqualTo(401);
            assertThat(system.getNoWait(gatewayBrowser, path).statusCode())
                    .as("encoded aliases must revalidate at the gateway: " + path).isEqualTo(401);
        }
    }

    @Test
    void changedRoleRevokesGatewayAndDirectSessionsImmediately() throws Exception {
        var account = system.uniqueFixtureUser("role", "admin", "normal");
        var gatewayBrowser = system.newBrowser();
        var directBrowser = system.newBrowser();
        assertThat(system.login(gatewayBrowser, system.csrf(gatewayBrowser), account).response.statusCode())
                .isEqualTo(200);
        assertThat(system.login(directBrowser, system.csrf(directBrowser), account).response.statusCode())
                .isEqualTo(200);
        system.setRole(account.account(), "user");
        assertThat(system.getNoWait(gatewayBrowser, "/api/v1/admin/users/me").statusCode())
                .as("the gateway rejects a session with a stale role").isEqualTo(401);
        assertThat(system.directGet(directBrowser, "/api/v1/admin/users/me", Map.of()).statusCode())
                .as("the owner checks the separate direct session independently").isEqualTo(401);
        var fresh = system.newBrowser();
        assertThat(system.login(fresh, system.csrf(fresh), account).response.statusCode()).isEqualTo(200);
        assertThat(system.getNoWait(fresh, "/api/v1/admin/users/me").statusCode())
                .as("fresh authentication carries the current user role").isEqualTo(403);
    }

    @Test
    void internalVerificationRequiresItsOwnServiceIdentityAndIgnoresBrowserAuthorization() throws Exception {
        var administrator = system.newBrowser();
        assertThat(system.login(administrator, system.csrf(administrator), system.administrator).response
                .statusCode()).isEqualTo(200);
        String administratorSession = sessionCookieValue(administrator);

        var verified = system.internalVerify(administratorSession, "gateway", system.internalCredential);
        assertThat(verified.statusCode()).as(verified.body()).isEqualTo(200);
        var data = JSON.readTree(verified.body()).path("data");
        assertThat(data.path("role").asText()).isEqualTo("admin");
        assertThat(data.path("account").asText()).isEqualTo("http_admin");
        assertThat(data.size()).isEqualTo(3);

        var ordinary = system.newBrowser();
        assertThat(system.login(ordinary, system.csrf(ordinary), system.ordinaryUser).response.statusCode())
                .isEqualTo(200);
        var ordinaryVerified = system.internalVerify(sessionCookieValue(ordinary), "gateway",
                system.internalCredential);
        assertThat(JSON.readTree(ordinaryVerified.body()).path("data").path("role").asText())
                .as("the gateway receives the authoritative role").isEqualTo("user");
        assertThat(system.internalVerify(sessionCookieValue(ordinary), "/api/v1/admin/users/me",
                "gateway", system.internalCredential).statusCode())
                .as("the user service independently refuses an administrative target for a normal role")
                .isEqualTo(403);

        assertThat(system.internalVerify(administratorSession, "gateway", "forged-" + UUID.randomUUID())
                .statusCode()).isEqualTo(403);
        assertThat(system.internalVerify(administratorSession, "some-browser", system.internalCredential)
                .statusCode()).isEqualTo(403);
        assertThat(system.internalVerify(administratorSession, null, null).statusCode()).isEqualTo(403);
        assertThat(system.internalVerify("no-such-session", "gateway", system.internalCredential).statusCode())
                .isEqualTo(401);

        var browserAuthorized = system.directPost(administrator, "/internal/v1/identity/verify",
                Map.of("Content-Type", "application/json"),
                JSON.writeValueAsString(Map.of("sessionId", administratorSession)));
        assertThat(browserAuthorized.statusCode())
                .as("a valid administrator session cannot authorize the internal interface")
                .isEqualTo(403);
    }

    @Test
    void publicGatewayDoesNotExposeInternalOrManagementPaths() throws Exception {
        assertThat(system.gatewayGet("/internal/v1/identity/verify").statusCode()).isEqualTo(404);
        assertThat(system.gatewayPost("/internal/v1/identity/verify",
                Map.of("Content-Type", "application/json", "X-Internal-Service", "gateway",
                        "X-Internal-Credential", system.internalCredential),
                JSON.writeValueAsString(Map.of("sessionId", "anything"))).statusCode())
                .as("forged internal credentials do not make the internal path public").isEqualTo(404);
        assertThat(system.gatewayGet("/actuator/health").statusCode())
                .as("management endpoints stay on the separate management port").isEqualTo(404);
    }

    @Test
    void auditPersistsAuthenticationAndPermissionFactsWithoutCredentialMaterial() throws Exception {
        var ordinary = system.uniqueFixtureUser("aud", "user", "normal");
        var ordinaryBrowser = system.newBrowser();
        assertThat(system.login(ordinaryBrowser, system.csrf(ordinaryBrowser), ordinary).response.statusCode())
                .isEqualTo(200);
        assertThat(system.getNoWait(ordinaryBrowser, "/api/v1/admin/users/me").statusCode()).isEqualTo(403);
        String ordinarySession = sessionCookieValue(ordinaryBrowser);

        var wrongPasswordBrowser = system.newBrowser();
        var wrongPassword = system.login(wrongPasswordBrowser, system.csrf(wrongPasswordBrowser),
                new AuthenticationFlowSupport.FixtureUser(ordinary.account(), "wrong-" + UUID.randomUUID(),
                        "user", "normal"));
        assertThat(wrongPassword.response.statusCode()).isEqualTo(401);

        var disabled = system.uniqueFixtureUser("audd", "user", "disabled");
        var disabledBrowser = system.newBrowser();
        var disabledLogin = system.login(disabledBrowser, system.csrf(disabledBrowser), disabled);
        assertThat(disabledLogin.response.statusCode()).isEqualTo(403);

        var revalidated = system.uniqueFixtureUser("audr", "user", "normal");
        var revalidatedBrowser = system.newBrowser();
        assertThat(system.login(revalidatedBrowser, system.csrf(revalidatedBrowser), revalidated).response
                .statusCode()).isEqualTo(200);
        system.setStatus(revalidated.account(), "disabled");
        assertThat(system.getNoWait(revalidatedBrowser, "/api/v1/users/me").statusCode()).isEqualTo(401);

        assertThat(system.auditCount("LOGIN", "SUCCESS", ordinary.account())).isPositive();
        assertThat(system.auditCount("ADMIN_ACCESS", "DENIED", ordinary.account())).isPositive();
        assertThat(system.auditCount("LOGIN", "REJECTED", ordinary.account())).isPositive();
        assertThat(system.auditCount("LOGIN", "REJECTED", disabled.account())).isPositive();
        assertThat(system.auditCount("IDENTITY_CHECK", "REJECTED", revalidated.account())).isPositive();

        String dump = system.auditDump();
        assertThat(dump)
                .as("audit rows contain no password, hash, session id or service credential")
                .doesNotContain(system.administrator.password(), ordinary.password(), disabled.password(),
                        revalidated.password(), system.passwordHash(ordinary.account()),
                        ordinarySession, system.internalCredential);
    }

    @Test
    void sourceAddressFailuresBlockEveryAccountFromThatSourceWithoutRevealingAccountExistence()
            throws Exception {
        String source = "127.30.1.1";
        var browser = system.newBrowserAt(source);
        var token = system.csrf(browser);
        for (int index = 0; index < 10; index++) {
            assertCredentialRejection(system.loginRaw(browser, token, unknownAccount("shared"), Map.of()));
        }

        var unknown = system.loginRaw(browser, token, unknownAccount("blocked"), Map.of());
        var existing = system.loginRaw(browser, token, new AuthenticationFlowSupport.FixtureUser(
                system.ordinaryUser.account(), "wrong-" + UUID.randomUUID(), "user", "normal"), Map.of());
        assertRateLimited(unknown);
        assertRateLimited(existing);
        assertThat(JSON.readTree(unknown.body()).path("message").asText())
                .as("429 must not reveal whether the account exists")
                .isEqualTo(JSON.readTree(existing.body()).path("message").asText());

        assertThat(system.csrf(system.newBrowserAt(source)).response.statusCode())
                .as("only login is limited; the CSRF endpoint still serves a blocked source").isEqualTo(200);
        assertThat(system.getNoWait(system.newBrowserAt(source), "/api/v1/users/me").statusCode())
                .as("an anonymous protected read is still an authentication rejection, not a rate limit")
                .isEqualTo(401);

        var keys = system.redisKeys(system.loginRateLimitNamespace() + ":*");
        assertThat(keys)
                .anyMatch(key -> key.endsWith(":source:" + source + ":failures"))
                .anyMatch(key -> key.endsWith(":source:" + source + ":blocked"));
        for (String key : keys) {
            assertThat(key).as("rate-limit keys carry no credential material")
                    .doesNotContain("password", "secret", system.internalCredential);
        }
    }

    @Test
    void accountLimitSpansSourcesAndUsesTheAuthenticationNormalization() throws Exception {
        var target = system.uniqueFixtureUser("acct", "user", "normal");
        String wrong = "wrong-" + UUID.randomUUID();
        for (int index = 1; index <= 10; index++) {
            var browser = system.newBrowserAt("127.31.1." + index);
            var token = system.csrf(browser);
            String variant = switch (index % 3) {
                case 0 -> " " + target.account().toUpperCase(Locale.ROOT) + " ";
                case 1 -> target.account().substring(0, 1).toUpperCase(Locale.ROOT)
                        + target.account().substring(1);
                default -> target.account();
            };
            assertCredentialRejection(system.loginRaw(browser, token,
                    new AuthenticationFlowSupport.FixtureUser(variant, wrong, "user", "normal"), Map.of()));
        }

        var blockedBrowser = system.newBrowserAt("127.31.2.1");
        assertRateLimited(system.loginRaw(blockedBrowser, system.csrf(blockedBrowser),
                new AuthenticationFlowSupport.FixtureUser(
                        "  " + target.account().toUpperCase(Locale.ROOT) + "  ", wrong, "user", "normal"),
                Map.of()));

        var otherBrowser = system.newBrowserAt("127.31.1.1");
        assertCredentialRejection(system.loginRaw(otherBrowser, system.csrf(otherBrowser),
                unknownAccount("other"), Map.of()));
    }

    @Test
    void concurrentFailuresAdmitExactlyTheThreshold() throws Exception {
        String source = "127.32.1.1";
        int count = 20;
        var browsers = new ArrayList<AuthenticationFlowSupport.Browser>();
        var tokens = new ArrayList<AuthenticationFlowSupport.CsrfToken>();
        for (int index = 0; index < count; index++) {
            var browser = system.newBrowserAt(source);
            browsers.add(browser);
            tokens.add(system.csrf(browser));
        }
        var credentials = unknownAccount("race");
        var start = new java.util.concurrent.CountDownLatch(1);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(count);
        try {
            var futures = new ArrayList<java.util.concurrent.Future<HttpResponse<String>>>();
            for (int index = 0; index < count; index++) {
                int position = index;
                futures.add(executor.submit(() -> {
                    start.await();
                    return system.loginRaw(browsers.get(position), tokens.get(position), credentials, Map.of());
                }));
            }
            start.countDown();
            var responses = new ArrayList<HttpResponse<String>>();
            for (var future : futures) {
                responses.add(future.get(30, TimeUnit.SECONDS));
            }
            assertThat(responses).allSatisfy(response ->
                    assertThat(response.statusCode()).as(response.body()).isIn(401, 429));
            assertThat(responses).filteredOn(response -> response.statusCode() == 401).hasSize(10);
            assertThat(responses).filteredOn(response -> response.statusCode() == 429).hasSize(10);
            responses.stream().filter(response -> response.statusCode() == 429)
                    .forEach(this::assertRateLimited);
        } finally {
            executor.shutdownNow();
        }

        var afterwards = system.newBrowserAt(source);
        assertRateLimited(system.loginRaw(afterwards, system.csrf(afterwards),
                unknownAccount("after"), Map.of()));
    }

    @Test
    void forgedForwardingAndInternalHeadersCannotChooseTheCountingSource() throws Exception {
        String actualSource = "127.33.1.1";
        var browser = system.newBrowserAt(actualSource);
        var token = system.csrf(browser);
        for (int index = 0; index < 10; index++) {
            assertCredentialRejection(system.loginRaw(browser, token, unknownAccount("forge"),
                    forgedHeaders(index)));
        }
        assertRateLimited(system.loginRaw(browser, token, unknownAccount("forge"), forgedHeaders(20)));

        var otherSource = system.newBrowserAt("127.33.1.2");
        assertCredentialRejection(system.loginRaw(otherSource, system.csrf(otherSource),
                unknownAccount("forge"), forgedHeaders(0)));

        var sourceKeys = system.redisKeys(system.loginRateLimitNamespace() + ":source:*");
        assertThat(sourceKeys)
                .anyMatch(key -> key.endsWith(":source:" + actualSource + ":blocked"))
                .noneMatch(key -> key.contains("198.51.") || key.contains("203.0.113.")
                        || key.contains("192.0.2.") || key.contains("198.18."));
    }

    @Test
    void aSuccessfulLoginDoesNotResetTheSourceFailureWindow() throws Exception {
        String source = "127.35.1.1";
        var successful = system.uniqueFixtureUser("suc", "user", "normal");
        var failing = system.newBrowserAt(source);
        var failingToken = system.csrf(failing);
        assertCredentialRejection(system.loginRaw(failing, failingToken, unknownAccount("keep"), Map.of()));

        var successBrowser = system.newBrowserAt(source);
        var success = system.loginRaw(successBrowser, system.csrf(successBrowser), successful, Map.of());
        assertThat(success.statusCode()).as(success.body()).isEqualTo(200);

        for (int index = 0; index < 9; index++) {
            assertCredentialRejection(system.loginRaw(failing, failingToken, unknownAccount("keep"),
                    Map.of()));
        }
        assertRateLimited(system.loginRaw(failing, failingToken, unknownAccount("keep"), Map.of()));
    }

    @Test
    void aBlockExpiresOnItsOwnAndRepeatedRejectionsDoNotExtendIt() throws Exception {
        String source = "127.36.1.1";
        var eventual = system.uniqueFixtureUser("exp", "user", "normal");
        var browser = system.newBrowserAt(source);
        var token = system.csrf(browser);
        for (int index = 0; index < 10; index++) {
            assertCredentialRejection(system.loginRaw(browser, token, unknownAccount("expire"), Map.of()));
        }
        String blockKey = system.loginRateLimitNamespace() + ":source:" + source + ":blocked";
        long armed = system.redisPttl(blockKey);
        assertThat(armed).as("the 10th failure must arm the test block")
                .isBetween(1L, 30_000L);
        var keys = system.redisKeys(system.loginRateLimitNamespace() + ":source:" + source + ":*");
        assertThat(keys).anyMatch(key -> key.endsWith(":failures"))
                .anyMatch(key -> key.endsWith(":blocked"));
        for (String key : keys) {
            assertThat(key).doesNotContain(system.administrator.password(), eventual.password(),
                    system.internalCredential);
        }

        for (int index = 0; index < 3; index++) {
            assertRateLimited(system.loginRaw(browser, token, unknownAccount("expire"), Map.of()));
        }
        long afterRejections = system.redisPttl(blockKey);
        assertThat(afterRejections).as("rejected logins must not extend their own block")
                .isPositive().isLessThan(armed);

        // Time is controllable in tests: shortening the keys is the equivalent of waiting out the
        // configured block without making the suite sleep for tens of seconds.
        for (String key : keys) {
            system.expireSoon(key);
        }

        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (system.redisPttl(blockKey) != -2 && System.nanoTime() < deadline) {
            Thread.sleep(100);
        }
        assertThat(system.redisPttl(blockKey)).as("the block expires without further failures")
                .isEqualTo(-2);

        var fresh = system.newBrowserAt(source);
        var login = system.loginRaw(fresh, system.csrf(fresh), eventual, Map.of());
        assertThat(login.statusCode()).as("the correct login works after the block expires: %s",
                login.body()).isEqualTo(200);
    }

    @Test
    void aDirectUntrustedClientCannotChooseItsCountingSource() throws Exception {
        String source = "127.34.1.1";
        var browser = system.newBrowserAt(source);
        var token = system.csrfDirect(browser);
        for (int index = 0; index < 10; index++) {
            assertCredentialRejection(system.directLoginRaw(browser, token, unknownAccount("direct"),
                    Map.of("X-Internal-Client-Address", "198.18.1." + (10 + index),
                            "Forwarded", "for=198.51.100." + (10 + index),
                            "X-Forwarded-For", "203.0.113." + (10 + index))));
        }
        assertRateLimited(system.directLoginRaw(browser, token, unknownAccount("direct"),
                Map.of("X-Internal-Client-Address", "198.18.1.99")));
        assertThat(system.redisKeys(system.loginRateLimitNamespace() + ":source:*"))
                .anyMatch(key -> key.endsWith(":source:" + source + ":blocked"))
                .noneMatch(key -> key.contains("198.18.") || key.contains("198.51.")
                        || key.contains("203.0.113."));
    }

    @Test
    void signedInUserReadsUpdatesAndClearsOwnPhoneThroughTheGateway() throws Exception {
        String phone = "+8613800138000";
        var user = system.uniqueFixtureUser("prof", "user", "normal");
        var browser = system.newBrowserAt("127.41.1.1");
        assertThat(system.login(browser, system.csrf(browser), user).response.statusCode()).isEqualTo(200);
        var token = system.csrf(browser);

        var initial = system.get(browser, "/api/v1/users/me/profile");
        assertThat(initial.statusCode()).as(initial.body()).isEqualTo(200);
        assertThat(JSON.readTree(initial.body()).path("data").path("phone").isNull()).isTrue();

        var updated = system.post(browser, "/api/v1/users/me/profile", "application/json",
                token.headerName(), token.token(), JSON.writeValueAsString(Map.of(
                        "nickname", "选手甲", "bio", "简介", "phone", "  " + phone + "  ")));
        assertThat(updated.statusCode()).as(updated.body()).isEqualTo(200);
        assertThat(JSON.readTree(updated.body()).path("data").path("phone").asText()).isEqualTo(phone);
        try (var connection = system.connect();
             var statement = connection.prepareStatement(
                     "SELECT phone, phone_digits FROM user_account WHERE account = ?")) {
            statement.setString(1, user.account());
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo(phone);
                assertThat(rows.getString(2)).isEqualTo(phone.substring(1));
            }
        }

        var cleared = system.post(browser, "/api/v1/users/me/profile", "application/json",
                token.headerName(), token.token(), "{\"nickname\":\"选手甲\",\"bio\":null,\"phone\":null}");
        assertThat(cleared.statusCode()).as(cleared.body()).isEqualTo(200);
        assertThat(JSON.readTree(cleared.body()).path("data").path("phone").isNull()).isTrue();
        try (var connection = system.connect();
             var statement = connection.prepareStatement(
                     "SELECT phone, phone_digits FROM user_account WHERE account = ?")) {
            statement.setString(1, user.account());
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isNull();
                assertThat(rows.getString(2)).isNull();
            }
        }
    }

    @Test
    void publicRegistrationCreatesOnlyAnOrdinaryUserAndSignsInWithTheNormalizedAccount() throws Exception {
        String account = "Reg" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String password = "Reg-pass-2026!";
        var browser = system.newBrowserAt("127.40.1.1");
        var token = system.csrf(browser);
        String csrfSessionId = sessionCookieValue(browser);

        var registered = system.registerRaw(browser, token,
                system.registerBody("  " + account.toUpperCase(Locale.ROOT) + "  ", password, password));
        assertThat(registered.statusCode()).as(registered.body()).isEqualTo(200);
        var body = JSON.readTree(registered.body());
        assertThat(body.path("code").asInt(-1)).isEqualTo(0);
        assertThat(body.path("data").isNull()).isTrue();
        assertThat(browser.cookie("BJSESSION")).as("registration must not change the session id")
                .isEqualTo(csrfSessionId);
        assertBasicContract(registered, "/api/v1/auth/register");

        try (var connection = system.connect();
             var statement = connection.prepareStatement(
                     "SELECT role, status, auth_epoch, password_hash FROM user_account WHERE account = ?")) {
            statement.setString(1, account.toLowerCase(Locale.ROOT));
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo("user");
                assertThat(rows.getString(2)).isEqualTo("normal");
                assertThat(rows.getLong(3)).isZero();
                assertThat(rows.getString(4)).startsWith("{argon2}");
            }
        }
        assertThat(system.auditCount("REGISTER", "SUCCESS", account.toLowerCase(Locale.ROOT))).isEqualTo(1);
        assertThat(system.auditDump()).doesNotContain(password);

        var logins = system.login(browser, token,
                new AuthenticationFlowSupport.FixtureUser(account.toUpperCase(Locale.ROOT), password,
                        "user", "normal"));
        assertThat(logins.response().statusCode()).as(logins.response().body()).isEqualTo(200);
        assertSessionCookie(logins.response(), browser);
    }

    @Test
    void registrationRejectsPrivilegeFieldsAndMalformedCredentialsWithoutCreatingAccounts() throws Exception {
        String account = "Bad" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        var browser = system.newBrowserAt("127.40.2.1");
        var token = system.csrf(browser);

        var privileged = system.registerRaw(browser, token,
                "{\"account\":\"" + account + "\",\"password\":\"Reg-pass-2026!\","
                        + "\"confirmation\":\"Reg-pass-2026!\",\"role\":\"admin\"}");
        assertThat(privileged.statusCode()).as(privileged.body()).isEqualTo(400);
        assertThat(JSON.readTree(privileged.body()).path("code").asInt(-1)).isEqualTo(40000);

        var mismatch = system.registerRaw(browser, token,
                system.registerBody(account, "Reg-pass-2026!", "Reg-pass-2027!"));
        assertThat(mismatch.statusCode()).as(mismatch.body()).isEqualTo(400);
        assertThat(JSON.readTree(mismatch.body()).path("code").asInt(-1)).isEqualTo(40000);

        var shortAccount = system.registerRaw(browser, token,
                system.registerBody("abc", "Reg-pass-2026!", "Reg-pass-2026!"));
        assertThat(shortAccount.statusCode()).as(shortAccount.body()).isEqualTo(400);
        assertThat(JSON.readTree(shortAccount.body()).path("code").asInt(-1)).isEqualTo(40000);

        try (var connection = system.connect();
             var statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM user_account WHERE account = ?")) {
            statement.setString(1, account.toLowerCase(Locale.ROOT));
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getLong(1)).isZero();
            }
        }
    }

    @Test
    void registrationConflictsAreNormalizedAndCountedIndependentlyOfLoginLimits() throws Exception {
        String source = "127.40.3.1";
        var browser = system.newBrowserAt(source);
        var token = system.csrf(browser);
        String account = "Dup" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String password = "Reg-pass-2026!";

        var first = system.registerRaw(browser, token, system.registerBody(account, password, password));
        assertThat(first.statusCode()).as(first.body()).isEqualTo(200);

        for (int index = 0; index < 10; index++) {
            var conflict = system.registerRaw(browser, token,
                    system.registerBody(" " + account.toUpperCase(Locale.ROOT) + " ", password, password));
            assertThat(conflict.statusCode()).as(conflict.body()).isEqualTo(409);
            assertThat(JSON.readTree(conflict.body()).path("code").asInt(-1)).isEqualTo(40901);
        }

        var blocked = system.registerRaw(browser, token,
                system.registerBody(account, password, password));
        assertRegisterRateLimited(blocked);
        assertThat(system.redisKeys(system.registerRateLimitNamespace() + ":*"))
                .anyMatch(key -> key.endsWith(":account:" + account.toLowerCase(Locale.ROOT) + ":blocked"));
        assertThat(system.auditCount("REGISTER", "REJECTED", account.toLowerCase(Locale.ROOT))).isEqualTo(10);

        assertCredentialRejection(system.loginRaw(browser, token, unknownAccount("still"), Map.of()));
        assertThat(system.redisKeys(system.loginRateLimitNamespace() + ":*"))
                .doesNotContain(system.registerRateLimitNamespace() + ":account:" + account + ":blocked");
    }

    @Test
    void registrationDoesNotConsumeBudgetOnMalformedRequestsAndRegistrationRateLimitHasItsOwnRetryAfter()
            throws Exception {
        String source = "127.40.4.1";
        var browser = system.newBrowserAt(source);
        var token = system.csrf(browser);
        for (int index = 0; index < 12; index++) {
            var malformed = system.registerRaw(browser, token,
                    system.registerBody("bad" + index, "abc", "abc"));
            assertThat(malformed.statusCode()).as(malformed.body()).isEqualTo(400);
        }
        String account = "Good" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        var valid = system.registerRaw(browser, token,
                system.registerBody(account, "Reg-pass-2026!", "Reg-pass-2026!"));
        assertThat(valid.statusCode()).as(valid.body()).isEqualTo(200);
    }

    private void assertRegisterRateLimited(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(429);
        var body = JSON.readTree(response.body());
        assertThat(body.path("code").asInt(-1)).isEqualTo(42901);
        assertThat(body.path("data").size()).as("429 data exposes only the retry delay").isEqualTo(1);
        long header = Long.parseLong(response.headers().firstValue("Retry-After").orElseThrow());
        long data = body.path("data").path("retryAfterSeconds").asLong();
        assertThat(header).as("Retry-After and data.retryAfterSeconds must agree").isEqualTo(data);
        assertThat(data).isPositive();
    }

    private AuthenticationFlowSupport.FixtureUser unknownAccount(String prefix) {
        return new AuthenticationFlowSupport.FixtureUser(
                prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8),
                "wrong-" + UUID.randomUUID(), "user", "normal");
    }

    private Map<String, String> forgedHeaders(int index) {
        return Map.of(
                "Forwarded", "for=198.51.100." + (10 + index),
                "X-Forwarded-For", "203.0.113." + (10 + index),
                "X-Real-IP", "192.0.2." + (10 + index),
                "X-Internal-Client-Address", "198.18.0." + (10 + index));
    }

    private void assertCredentialRejection(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(401);
        assertThat(JSON.readTree(response.body()).path("code").asInt(-1)).isEqualTo(40101);
    }

    private void assertRateLimited(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(429);
        var body = JSON.readTree(response.body());
        assertThat(body.path("code").asInt(-1)).isEqualTo(42900);
        assertThat(body.path("data").size()).as("429 data exposes only the retry delay").isEqualTo(1);
        long header = Long.parseLong(response.headers().firstValue("Retry-After").orElseThrow());
        long data = body.path("data").path("retryAfterSeconds").asLong();
        assertThat(header).as("Retry-After and data.retryAfterSeconds must agree").isEqualTo(data);
        assertThat(data).isPositive();
    }

    @Test
    void disabledAccountIsRefusedBeforeGatewayProxiesSubmissionsOrRuns() throws Exception {
        var account = system.uniqueFixtureUser("cguser", "user", "normal");
        var browser = system.newBrowser();
        var login = system.login(browser, system.csrf(browser), account);
        assertThat(login.response.statusCode()).as(login.response.body()).isEqualTo(200);
        assertThat(system.get(browser, "/api/v1/users/me").statusCode()).isEqualTo(200);

        var delivered = new CopyOnWriteArrayList<String>();
        try (var probe = system.registerSubmissionProbe(delivered)) {
            var submissionBody = "{\"problemId\":1,\"readVersionId\":1,\"language\":\"JAVA21\","
                    + "\"environmentId\":\"java21\",\"sourceCode\":\"class Main {}\","
                    + "\"requestKey\":\"cg-disabled-post\",\"scenario\":\"PRACTICE\"}";
            var runBody = "{\"problemId\":1,\"sourceCode\":\"class Main {}\","
                    + "\"customInput\":\"1\",\"requestKey\":\"cg-disabled-run\"}";
            var activePost = probeRequest(browser, "POST", "/api/v1/submissions", submissionBody);
            assertThat(activePost.statusCode()).as(activePost.body()).isEqualTo(200);
            var activeGet = probeRequest(browser, "GET", "/api/v1/submissions/42/rounds", null);
            assertThat(activeGet.statusCode()).as(activeGet.body()).isEqualTo(200);
            var activeRun = probeRequest(browser, "POST", "/api/v1/runs", runBody);
            assertThat(activeRun.statusCode()).as(activeRun.body()).isEqualTo(200);
            var activeRunDetail = probeRequest(browser, "GET", "/api/v1/runs/42", null);
            assertThat(activeRunDetail.statusCode()).as(activeRunDetail.body()).isEqualTo(200);
            var publicProblem = probeRequest(browser, "GET", "/api/v1/problems", null);
            assertThat(publicProblem.statusCode()).as(publicProblem.body()).isEqualTo(200);
            assertThat(JSON.readTree(publicProblem.body()).path("code").asInt(-1)).isZero();
            assertThat(delivered).as("active user reaches the submission probe")
                    .anyMatch(line -> line.startsWith("POST /api/v1/submissions?"))
                    .anyMatch(line -> line.startsWith("GET /api/v1/submissions/42/rounds?"))
                    .anyMatch(line -> line.startsWith("POST /api/v1/runs?"))
                    .anyMatch(line -> line.startsWith("GET /api/v1/runs/42?"));

            system.setStatus(account.account(), "disabled");
            int before = delivered.size();
            var cases = List.of(
                    Map.entry("POST", "/api/v1/submissions"),
                    Map.entry("GET", "/api/v1/submissions"),
                    Map.entry("GET", "/api/v1/submissions/42"),
                    Map.entry("GET", "/api/v1/submissions/42/rounds"),
                    Map.entry("POST", "/api/v1/runs"),
                    Map.entry("GET", "/api/v1/runs/42"),
                    Map.entry("GET", "/api/v1/runs/42/output/1"));
            for (var entry : cases) {
                String method = entry.getKey();
                String path = entry.getValue();
                var rejected = probeRequest(browser, method, path, "{}");
                assertThat(rejected.statusCode()).as("%s %s: %s", method, path, rejected.body()).isEqualTo(401);
                assertThat(JSON.readTree(rejected.body()).path("code").asInt(-1)).isEqualTo(40100);
            }
            assertThat(delivered).as("disabled session must not be proxied downstream").hasSize(before);

            var stillPublic = probeRequest(browser, "GET", "/api/v1/problems", null);
            assertThat(stillPublic.statusCode()).as(stillPublic.body()).isEqualTo(200);
            assertThat(delivered).as("public problem list must not be proxied to the submission probe")
                    .hasSize(before);
        }
    }

    private HttpResponse<String> probeRequest(AuthenticationFlowSupport.Browser browser, String method,
                                              String path, String body) throws Exception {
        var request = HttpRequest.newBuilder(system.gatewayUri(system.probe(path)))
                .timeout(Duration.ofSeconds(10))
                .header("Cookie", "BJSESSION=" + browser.cookie("BJSESSION"))
                .method(method, HttpRequest.BodyPublishers.ofString(
                        body == null ? "" : body, StandardCharsets.UTF_8))
                .build();
        return system.performRaw(request);
    }

    private void assertLoginError(HttpResponse<String> response, int status, int code,
                                  AuthenticationFlowSupport.Browser browser) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        var body = JSON.readTree(response.body());
        assertThat(body.path("code").asInt(-1)).isEqualTo(code);
        assertThat(body.path("data").isNull()).isTrue();
        assertThat(browser.hasCookie("BJSESSION")).isTrue();
    }

    private void assertBasicContract(HttpResponse<String> response, String path) {
        assertThat(response.headers().allValues("Cache-Control").stream()
                .flatMap(value -> Arrays.stream(value.toLowerCase(Locale.ROOT).split(",")))
                .map(String::strip).toList()).contains("no-store");
        assertThat(response.headers().firstValue("X-Request-ID")).as(path).isPresent();
    }

    private void assertSessionCookie(HttpResponse<String> response,
                                     AuthenticationFlowSupport.Browser browser) {
        var sessionCookies = response.headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("BJSESSION=")).toList();
        assertThat(sessionCookies).hasSize(1);
        String sessionCookie = sessionCookies.getFirst();
        assertThat(sessionCookie.substring("BJSESSION=".length()).split(";", 2)[0]).isNotBlank();
        var attributes = Arrays.stream(sessionCookie.toLowerCase(Locale.ROOT).split(";"))
                .map(String::strip).toList();
        assertThat(attributes).contains("httponly", "path=/", "samesite=lax").doesNotContain("secure");
        assertThat(browser.cookie("BJSESSION")).isNotBlank();
    }

    private String sessionCookieValue(AuthenticationFlowSupport.Browser browser) {
        return browser.cookie("BJSESSION");
    }
}
