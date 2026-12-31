package com.jack.bytejudge.submission.submission.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.submission.submission.application.HistoryFilters;
import com.jack.bytejudge.submission.submission.application.SubmissionService;
import com.jack.bytejudge.submission.submission.interfaces.http.dto.CreateSubmissionRequest;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import com.jack.bytejudge.submission.submission.domain.SubmissionAuthenticationException;

/** All reads are scoped to the session user; another user's id is indistinguishable from missing. */
@RestController
@RequestMapping(value = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class SubmissionController {
    private final SubmissionService submissions;

    public SubmissionController(SubmissionService submissions) {
        this.submissions = submissions;
    }

    @PostMapping(value = "/submissions", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Map<String, String>> create(@AuthenticationPrincipal SessionIdentity identity,
                                            @RequestBody byte[] rawBody, HttpServletRequest request) {
        var body = CreateSubmissionRequest.parse(rawBody);
        long id = submissions.accept(user(identity), body.problemId(), body.readVersionId(),
                body.language(), body.environmentId(), body.sourceCode(), body.requestKey(), body.scenario());
        return ApiResponse.success(Map.of("submissionId", Long.toString(id)),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/submissions")
    ApiResponse<SubmissionService.SubmissionPage> history(
            @AuthenticationPrincipal SessionIdentity identity,
            @RequestParam(required = false) Long problemId,
            @RequestParam(required = false) String verdict,
            @RequestParam(required = false) String language,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String scenario,
            @RequestParam(required = false) Long contestId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            HttpServletRequest request) {
        HistoryFilters filters = HistoryFilters.parse(problemId, verdict, language, status,
                scenario, contestId, from, to);
        return ApiResponse.success(submissions.history(user(identity), filters, pageNum, pageSize),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/submissions/{id:\\d+}")
    ApiResponse<Object> detail(@AuthenticationPrincipal SessionIdentity identity,
                               @PathVariable long id, HttpServletRequest request) {
        return ApiResponse.success(submissions.detail(user(identity), id),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/submissions/{id:\\d+}/rounds")
    ApiResponse<List<?>> rounds(@AuthenticationPrincipal SessionIdentity identity,
                                @PathVariable long id, HttpServletRequest request) {
        return ApiResponse.success(submissions.rounds(user(identity), id),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/me/statistics")
    ApiResponse<SubmissionService.Statistics> statistics(@AuthenticationPrincipal SessionIdentity identity,
                                                         HttpServletRequest request) {
        return ApiResponse.success(submissions.statistics(user(identity)),
                RequestLogFilter.requestId(request));
    }

    private static long user(SessionIdentity identity) {
        if (identity == null) {
            throw new SubmissionAuthenticationException();
        }
        return identity.userId();
    }
}
