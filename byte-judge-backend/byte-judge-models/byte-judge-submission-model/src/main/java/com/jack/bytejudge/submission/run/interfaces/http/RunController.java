package com.jack.bytejudge.submission.run.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.submission.run.application.RunService;
import com.jack.bytejudge.submission.run.interfaces.http.dto.CreateRunRequest;
import com.jack.bytejudge.submission.submission.domain.SubmissionAuthenticationException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Independent runs: separate route and record from formal submissions. */
@RestController
@RequestMapping(value = "/api/v1/runs", produces = MediaType.APPLICATION_JSON_VALUE)
public class RunController {
    private final RunService runs;

    public RunController(RunService runs) {
        this.runs = runs;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Map<String, String>> create(@AuthenticationPrincipal SessionIdentity identity,
                                            @RequestBody byte[] rawBody, HttpServletRequest request) {
        var body = CreateRunRequest.parse(rawBody);
        long id = runs.submit(user(identity), body.problemId(), body.sourceCode(),
                body.customInput(), body.requestKey());
        return ApiResponse.success(Map.of("runId", Long.toString(id)),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/{id:\\d+}")
    ApiResponse<Object> detail(@AuthenticationPrincipal SessionIdentity identity,
                               @PathVariable long id, HttpServletRequest request) {
        return ApiResponse.success(runs.detail(user(identity), id),
                RequestLogFilter.requestId(request));
    }

    private static long user(SessionIdentity identity) {
        if (identity == null) {
            throw new SubmissionAuthenticationException();
        }
        return identity.userId();
    }
}
