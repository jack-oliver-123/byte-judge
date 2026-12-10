package com.jack.bytejudge.problem.publication.interfaces.http.controller;

import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.ContractErrorFilter;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.interfaces.http.ProblemErrorAdvice;
import com.jack.bytejudge.problem.publication.PublicationFixture;
import com.jack.bytejudge.problem.publication.application.ProblemPublicationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static com.jack.bytejudge.problem.publication.PublicationFixture.ENV;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Locks the publication protocol: paths, body shape, the decimal-string identifiers, the {@code
 * 40910} conflict payload and the error exit. Authentication, CSRF and live revalidation live in
 * the filter chain and are not exercised here, so this test covers protocol translation only.
 */
class AdminProblemPublicationControllerTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String URL = "/api/v1/admin/problems/11/publication";

    private final PublicationFixture fixture = new PublicationFixture();
    private final ProblemPublicationService service = fixture.service();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AdminProblemPublicationController(service))
                .setControllerAdvice(new ProblemErrorAdvice())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .addFilters(new RequestLogFilter(false), new ContractErrorFilter())
                .build();
        signInAsAdministrator();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void publishingReturnsTheServedVersionWithStringIdentifiers() throws Exception {
        fixture.rounds.pass(fixture.drafts.revision, fixture.digest(), ENV);

        JsonNode body = sendJson(URL, """
                {"expectedRevision": 3, "language": "JAVA_21", "environmentId": "%s"}
                """.formatted(ENV));

        assertThat(body.path("code").asInt(-1)).isZero();
        JsonNode data = body.path("data");
        assertThat(data.path("id").asString()).isEqualTo("11");
        assertThat(data.path("problemNo").asInt()).isEqualTo(1000);
        assertThat(data.path("problemStatus").asString()).isEqualTo("PUBLISHED");
        assertThat(data.path("repeated").asBoolean()).isFalse();
        JsonNode version = data.path("version");
        // Snowflake identifiers travel as decimal strings: a JavaScript number would lose precision.
        assertThat(version.path("versionId").isString()).isTrue();
        assertThat(version.path("validationRoundId").isString()).isTrue();
        assertThat(version.path("versionNo").asInt()).isEqualTo(1);
        assertThat(version.path("status").asString()).isEqualTo("PUBLISHED");
        assertThat(version.path("draftRevision").asLong()).isEqualTo(3L);
        assertThat(version.path("contentDigest").asString()).isEqualTo(fixture.digest());
        assertThat(version.path("language").asString()).isEqualTo("JAVA_21");
        assertThat(version.path("environmentId").asString()).isEqualTo(ENV);
        assertThat(version.path("publishedAt").asString()).isEqualTo("2026-12-09T10:00:00Z");
        assertThat(version.path("withdrawnAt").isNull()).isTrue();
    }

    @Test
    void aRefusedPublishAnswersWithTheConflictCodeAndTheFailingClause() throws Exception {
        var response = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"expectedRevision": 3, "language": "JAVA_21", "environmentId": "%s"}
                """.formatted(ENV))).andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(409);
        JsonNode body = JSON.readTree(response.getContentAsString());
        assertThat(body.path("code").asInt(-1)).isEqualTo(40910);
        assertThat(body.path("data").path("reason").asString()).isEqualTo("VALIDATION_NOT_PASSED");
        assertThat(body.path("data").path("currentRevision").asLong()).isEqualTo(3L);
        assertThat(body.path("data").path("currentContentDigest").asString())
                .isEqualTo(fixture.digest());
    }

    @Test
    void aMissingExpectedRevisionIsAnInvalidRequest() throws Exception {
        var response = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"language": "JAVA_21", "environmentId": "%s"}
                """.formatted(ENV))).andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(JSON.readTree(response.getContentAsString()).path("code").asInt(-1)).isEqualTo(40000);
    }

    @Test
    void anUnknownBodyFieldIsRejected() throws Exception {
        var response = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"expectedRevision": 3, "language": "JAVA_21", "environmentId": "%s", "force": true}
                """.formatted(ENV))).andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(JSON.readTree(response.getContentAsString()).path("code").asInt(-1)).isEqualTo(40000);
    }

    @Test
    void withdrawalReturnsTheWithdrawnVersionAndTheDraftState() throws Exception {
        fixture.rounds.pass(fixture.drafts.revision, fixture.digest(), ENV);
        sendJson(URL, """
                {"expectedRevision": 3, "language": "JAVA_21", "environmentId": "%s"}
                """.formatted(ENV));

        JsonNode body = sendJson(URL + "/withdrawal", """
                {"expectedRevision": 3}
                """);

        assertThat(body.path("code").asInt(-1)).isZero();
        assertThat(body.path("data").path("problemStatus").asString()).isEqualTo("DRAFT");
        assertThat(body.path("data").path("version").path("status").asString()).isEqualTo("WITHDRAWN");
        assertThat(body.path("data").path("version").path("withdrawnAt").asString())
                .isEqualTo("2026-12-09T10:00:00Z");
    }

    @Test
    void withdrawingSomethingNeverPublishedIsAnInvalidRequest() throws Exception {
        var response = mvc.perform(post(URL + "/withdrawal").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"expectedRevision": 3}
                        """)).andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(JSON.readTree(response.getContentAsString()).path("code").asInt(-1)).isEqualTo(40000);
    }

    @Test
    void theCurrentStateOfAnUnpublishedProblemHasNoVersion() throws Exception {
        var response = mvc.perform(get(URL)).andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(200);
        JsonNode data = JSON.readTree(response.getContentAsString()).path("data");
        assertThat(data.path("problemStatus").asString()).isEqualTo("DRAFT");
        assertThat(data.path("version").isNull()).isTrue();
    }

    @Test
    void aGuestIsRejectedByTheControllerWhenNoIdentityReachesIt() throws Exception {
        SecurityContextHolder.clearContext();

        var response = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {"expectedRevision": 3, "language": "JAVA_21", "environmentId": "%s"}
                """.formatted(ENV))).andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(JSON.readTree(response.getContentAsString()).path("code").asInt(-1)).isEqualTo(40100);
    }

    private JsonNode sendJson(String url, String payload) throws Exception {
        var response = mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return JSON.readTree(response.getContentAsString());
    }

    private static void signInAsAdministrator() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new SessionIdentity(9L, "admin", "admin", 0), null,
                        List.of(new SimpleGrantedAuthority("ROLE_admin"))));
    }
}
