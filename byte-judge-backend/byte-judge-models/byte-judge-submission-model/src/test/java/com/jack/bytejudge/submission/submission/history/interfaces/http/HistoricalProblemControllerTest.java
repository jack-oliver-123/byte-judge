package com.jack.bytejudge.submission.submission.history.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiError;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.ContractErrorFilter;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.submission.submission.application.SubmissionService;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository.SubmissionRecord;
import com.jack.bytejudge.submission.submission.history.application.port.HistoricalProblemClient;
import com.jack.bytejudge.submission.submission.interfaces.http.SubmissionErrorAdvice;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** FR-04: only the owner of a verified submission can read its bound historical snapshot. */
class HistoricalProblemControllerTest {
    private final SubmissionService submissions = mock(SubmissionService.class);
    private final HistoricalProblemClient problems = mock(HistoricalProblemClient.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(
                    new HistoricalProblemController(submissions, problems))
            .setControllerAdvice(new SubmissionErrorAdvice())
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .addFilters(new RequestLogFilter(false), new ContractErrorFilter())
            .build();

    @AfterEach
    void clear() { SecurityContextHolder.clearContext(); }

    @Test
    void ownVerifiedSubmissionReadsOnlyItsBoundVersion() throws Exception {
        signIn(7L);
        when(submissions.detail(7L, 42L)).thenReturn(record(7L, 42L, 500L));
        when(problems.read(1000L, 500L)).thenReturn(new HistoricalProblemClient.HistoricalProblem(
                500L, 1, "Old title", "EASY", List.of("tag"), "old statement", "in", "out",
                1000, 2000, 256, "JAVA_21", List.of()));

        mvc.perform(get("/api/v1/submissions/42/historical-problem"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.versionId").value(500))
                .andExpect(jsonPath("$.data.title").value("Old title"))
                .andExpect(jsonPath("$.data.programBase64").doesNotExist())
                .andExpect(jsonPath("$.data.hiddenInputs").doesNotExist());
    }

    @Test
    void unverifiedLegacySubmissionDoesNotReadAnyVersion() throws Exception {
        signIn(7L);
        when(submissions.detail(7L, 42L)).thenReturn(record(7L, 42L, null));

        mvc.perform(get("/api/v1/submissions/42/historical-problem"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ApiError.NOT_FOUND.code()));
        verifyNoInteractions(problems);
    }

    @Test
    void foreignSubmissionIsIndistinguishableFromMissing() throws Exception {
        signIn(8L);
        when(submissions.detail(8L, 42L))
                .thenThrow(new com.jack.bytejudge.submission.submission.domain.SubmissionNotFoundException());

        mvc.perform(get("/api/v1/submissions/42/historical-problem"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ApiError.NOT_FOUND.code()));
        verifyNoInteractions(problems);
    }

    @Test
    void internalPracticeStatusEndpointRequiresItsCredential() throws Exception {
        var guard = new PracticeStatusGuard("problem", "x".repeat(40));
        var controller = new PracticeStatusController(guard,
                mock(com.jack.bytejudge.submission.submission.history.application.PracticeStatusService.class));
        var internalMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new SubmissionErrorAdvice())
                .addFilters(new RequestLogFilter(false), new ContractErrorFilter())
                .build();
        internalMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/internal/v1/practice-status").contentType("application/json")
                        .content("{\"userId\":7,\"problemIds\":[\"1000\"]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(ApiError.ACCESS_DENIED.code()));
    }

    private static SubmissionRecord record(long userId, long id, Long verifiedVersionId) {
        return new SubmissionRecord(id, userId, 1000L, 3L, "env", "JAVA_21", "code",
                "key", "digest", "PRACTICE", null, verifiedVersionId, "env", "FINISHED", "AC",
                Instant.parse("2026-01-01T00:00:00Z"));
    }

    private static void signIn(long userId) {
        var identity = new SessionIdentity(userId, "member" + userId, "user", 1L);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                identity, null, List.of()));
    }
}
