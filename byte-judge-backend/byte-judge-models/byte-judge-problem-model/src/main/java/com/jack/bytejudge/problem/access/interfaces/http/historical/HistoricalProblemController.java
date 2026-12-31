package com.jack.bytejudge.problem.access.interfaces.http.historical;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.access.application.PublicProblemService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Internal read of one verified version's frozen public statement; hidden content never leaves. */
@RestController
public final class HistoricalProblemController {
    private final HistoricalProblemGuard guard;
    private final PublicProblemService problems;

    public HistoricalProblemController(HistoricalProblemGuard guard, PublicProblemService problems) {
        this.guard = guard;
        this.problems = problems;
    }

    @GetMapping(value = "/internal/v1/problems/{id:\\d+}/versions/{versionId:\\d+}",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<PublicProblemService.HistoricalProblem> read(
            @PathVariable long id, @PathVariable long versionId, HttpServletRequest request) {
        if (!guard.accepts(request)) {
            throw new HistoricalAccessDeniedException();
        }
        return ApiResponse.success(problems.historical(id, versionId),
                RequestLogFilter.requestId(request));
    }

    public static final class HistoricalAccessDeniedException extends RuntimeException { }
}
