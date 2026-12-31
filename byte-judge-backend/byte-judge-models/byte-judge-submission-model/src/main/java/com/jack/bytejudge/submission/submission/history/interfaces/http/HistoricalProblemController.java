package com.jack.bytejudge.submission.submission.history.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.submission.submission.application.SubmissionService;
import com.jack.bytejudge.submission.submission.domain.SubmissionAuthenticationException;
import com.jack.bytejudge.submission.submission.domain.SubmissionNotFoundException;
import com.jack.bytejudge.submission.submission.history.application.port.HistoricalProblemClient;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** FR-04: own submission -> its verified version snapshot, regardless of current publication. */
@RestController
public final class HistoricalProblemController {
    private final SubmissionService submissions;
    private final HistoricalProblemClient problems;

    public HistoricalProblemController(SubmissionService submissions, HistoricalProblemClient problems) {
        this.submissions = submissions;
        this.problems = problems;
    }

    @GetMapping(value = "/api/v1/submissions/{id:\\d+}/historical-problem",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<HistoricalProblemClient.HistoricalProblem> read(
            @AuthenticationPrincipal SessionIdentity identity,
            @PathVariable long id, HttpServletRequest request) {
        if (identity == null) {
            throw new SubmissionAuthenticationException();
        }
        var submission = submissions.detail(identity.userId(), id);
        if (submission.verifiedVersionId() == null) {
            throw new SubmissionNotFoundException();
        }
        return ApiResponse.success(
                problems.read(submission.problemId(), submission.verifiedVersionId()),
                RequestLogFilter.requestId(request));
    }
}
