package com.jack.bytejudge.submission.submission.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiError;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.ContractErrorFilter;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.submission.submission.application.SubmissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Protocol guard: identity comes only from the session; request bodies carry no userId. */
class SubmissionControllerTest {
    private final SubmissionService service = mock(SubmissionService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new SubmissionController(service))
            .setControllerAdvice(new SubmissionErrorAdvice())
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .addFilters(new RequestLogFilter(false), new ContractErrorFilter())
            .build();

    @AfterEach
    void clear() { SecurityContextHolder.clearContext(); }

    @Test
    void invalidHistoryFiltersCannotSilentlyBroadenTheQuery() throws Exception {
        signIn(7L);
        for (String param : List.of("language=CPP", "status=DONE", "scenario=RUN", "contestId=0",
                "problemId=-1", "verdict=BAD", "from=yesterday", "from=2026-01-02T00:00:00Z&to=2026-01-02T00:00:00Z")) {
            mvc.perform(get("/api/v1/submissions?" + param))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
        }
    }

    @Test
    void acceptedSubmissionReturnsDecimalStringId() throws Exception {
        signIn(7L);
        when(service.accept(7L, 1000L, 3L, "JAVA_21", "env", "code", "key", "PRACTICE")).thenReturn(42L);

        mvc.perform(post("/api/v1/submissions").contentType("application/json")
                        .content("{\"problemId\":1000,\"readVersionId\":3,\"language\":\"JAVA_21\","
                                + "\"environmentId\":\"env\",\"sourceCode\":\"code\","
                                + "\"requestKey\":\"key\",\"scenario\":\"PRACTICE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.submissionId").value("42"));
    }

    @Test
    void bodyWithForeignUserIdIsRejected() throws Exception {
        signIn(7L);
        mvc.perform(post("/api/v1/submissions").contentType("application/json")
                        .content("{\"problemId\":1000,\"readVersionId\":3,\"language\":\"JAVA_21\","
                                + "\"environmentId\":\"env\",\"sourceCode\":\"code\","
                                + "\"requestKey\":\"key\",\"scenario\":\"PRACTICE\",\"userId\":8}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ApiError.INVALID_REQUEST.code()));
    }

    @Test
    void historyIsOwnershipScopedByPrincipal() throws Exception {
        signIn(7L);
        var filters = com.jack.bytejudge.submission.submission.application.HistoryFilters.parse(
                null, null, null, null, null, null, null, null);
        when(service.history(7L, filters, 1, 20))
                .thenReturn(new SubmissionService.SubmissionPage(List.of(), 0L, 1, 20));

        mvc.perform(get("/api/v1/submissions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        verify(service).history(7L, filters, 1, 20);
    }

    @Test
    void statisticsIsOwnershipScopedByPrincipal() throws Exception {
        signIn(7L);
        when(service.statistics(7L)).thenReturn(new SubmissionService.Statistics(0, 0, 0, List.of()));
        mvc.perform(get("/api/v1/me/statistics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.submissions").value(0));
        verify(service).statistics(7L);
    }

    @Test
    void malformedIdProbeStaysNotFound() throws Exception {
        mvc.perform(get("/api/v1/submissions/skeleton-probe-1234"))
                .andExpect(status().isNotFound());
    }

    private static void signIn(long userId) {
        var identity = new SessionIdentity(userId, "member" + userId, "user", 1L);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                identity, null, List.of()));
    }
}
