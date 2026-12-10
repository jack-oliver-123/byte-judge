package com.jack.bytejudge.problem.access.interfaces.http.controller;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.access.application.PublicProblemService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Anonymous catalogue reads. Path ids are constrained to digits so malformed probes stay 404. */
@RestController
@RequestMapping(value = "/api/v1/problems", produces = MediaType.APPLICATION_JSON_VALUE)
public class PublicProblemController {
    private final PublicProblemService problems;

    public PublicProblemController(PublicProblemService problems) {
        this.problems = problems;
    }

    @GetMapping
    ApiResponse<PublicProblemService.PublicPage> page(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String difficulty,
            @RequestParam(required = false) java.util.List<String> tags,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            HttpServletRequest request) {
        return ApiResponse.success(problems.page(keyword, difficulty, tags, pageNum, pageSize),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/{id:\\d+}")
    ApiResponse<PublicProblemService.PublicProblem> detail(@PathVariable long id,
                                                           HttpServletRequest request) {
        return ApiResponse.success(problems.detail(id), RequestLogFilter.requestId(request));
    }

    @GetMapping("/{id:\\d+}/navigation")
    ApiResponse<PublicProblemService.Navigation> navigation(@PathVariable long id,
                                                            HttpServletRequest request) {
        return ApiResponse.success(problems.navigation(id), RequestLogFilter.requestId(request));
    }
}
