package com.jack.bytejudge.problem.access.interfaces.http.controller;

import com.jack.bytejudge.common.core.response.ApiError;
import com.jack.bytejudge.common.web.ContractErrorFilter;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.access.application.PublicProblemService;
import com.jack.bytejudge.problem.access.domain.ProblemNotAccessibleException;
import com.jack.bytejudge.problem.interfaces.http.ProblemErrorAdvice;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Anonymous protocol: decimal-string ids, sample-only detail and a uniform not-accessible 404. */
class PublicProblemControllerTest {
    private final PublicProblemService service = mock(PublicProblemService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PublicProblemController(service))
            .setControllerAdvice(new ProblemErrorAdvice())
            .addFilters(new RequestLogFilter(false), new ContractErrorFilter())
            .build();

    @Test
    void publicCatalogueRejectsPersonalFilter() throws Exception {
        doThrow(new com.jack.bytejudge.problem.admin.domain.DraftValidationException("guest"))
                .when(service)
                .page(nullable(String.class), nullable(String.class), nullable(List.class),
                        org.mockito.ArgumentMatchers.eq("PASSED"), nullable(Long.class), anyInt(), anyInt());
        mvc.perform(get("/api/v1/problems").param("practiceStatus", "PASSED"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
    }

    @Test
    void detailReturnsOnlyPublicFields() throws Exception {
        when(service.detail(11L, null)).thenReturn(new PublicProblemService.PublicProblem("11", "9011", 1000, 1,
                "Title", "EASY", List.of("tag"), "statement", "in", "out", 1000, 2000, 256,
                "JAVA_21", List.of(new PublicProblemService.Sample("SAMPLE_INPUT", 1, "sample")), null));

        mvc.perform(get("/api/v1/problems/11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("11"))
                .andExpect(jsonPath("$.data.problemNo").value(1000))
                .andExpect(jsonPath("$.data.samples[0].kind").value("SAMPLE_INPUT"))
                .andExpect(jsonPath("$.data.contentDigest").doesNotExist())
                .andExpect(jsonPath("$.data.programs").doesNotExist());
    }

    @Test
    void inaccessibleProblemIsAlwaysTheSameNotFound() throws Exception {
        doThrow(new ProblemNotAccessibleException()).when(service).detail(anyLong(), nullable(Long.class));
        mvc.perform(get("/api/v1/problems/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ApiError.NOT_FOUND.code()));
    }

    @Test
    void malformedIdDoesNotMatchTheRouteAndStaysNotFound() throws Exception {
        mvc.perform(get("/api/v1/problems/skeleton-probe-1234"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ApiError.NOT_FOUND.code()));
    }

    @Test
    void invalidPaginationIsBadRequest() throws Exception {
        doThrow(new com.jack.bytejudge.problem.admin.domain.DraftValidationException("invalid"))
                .when(service).page(nullable(String.class), nullable(String.class),
                        nullable(List.class), nullable(String.class), nullable(Long.class),
                        anyInt(), anyInt());
        mvc.perform(get("/api/v1/problems").param("pageSize", "3"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ApiError.INVALID_REQUEST.code()));
    }
}
