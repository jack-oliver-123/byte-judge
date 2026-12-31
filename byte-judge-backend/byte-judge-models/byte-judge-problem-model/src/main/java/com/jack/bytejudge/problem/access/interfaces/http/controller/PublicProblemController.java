package com.jack.bytejudge.problem.access.interfaces.http.controller;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.access.application.PublicProblemService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Anonymous catalogue reads, plus owner-scoped personal status when a session is present. */
@RestController
@RequestMapping(value = "/api/v1/problems", produces = MediaType.APPLICATION_JSON_VALUE)
public class PublicProblemController {
    private final PublicProblemService problems;

    public PublicProblemController(PublicProblemService problems) {
        this.problems = problems;
    }

    @GetMapping
    ResponseEntity<ApiResponse<PublicProblemService.PublicPage>> page(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String difficulty,
            @RequestParam(required = false) java.util.List<String> tags,
            @RequestParam(required = false) String practiceStatus,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @AuthenticationPrincipal SessionIdentity identity,
            HttpServletRequest request) {
        Long userId = identity == null ? null : identity.userId();
        var page = problems.page(keyword, difficulty, tags, practiceStatus, userId, pageNum, pageSize);
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(ApiResponse.success(page, RequestLogFilter.requestId(request)));
    }

    @GetMapping("/{id:\\d+}")
    ResponseEntity<ApiResponse<PublicProblemService.PublicProblem>> detail(
            @PathVariable long id,
            @AuthenticationPrincipal SessionIdentity identity,
            HttpServletRequest request) {
        Long userId = identity == null ? null : identity.userId();
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(ApiResponse.success(problems.detail(id, userId), RequestLogFilter.requestId(request)));
    }

    @GetMapping("/{id:\\d+}/navigation")
    ResponseEntity<ApiResponse<PublicProblemService.Navigation>> navigation(
            @PathVariable long id,
            @AuthenticationPrincipal SessionIdentity identity,
            HttpServletRequest request) {
        Long userId = identity == null ? null : identity.userId();
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(ApiResponse.success(problems.navigation(id, userId),
                        RequestLogFilter.requestId(request)));
    }
}
