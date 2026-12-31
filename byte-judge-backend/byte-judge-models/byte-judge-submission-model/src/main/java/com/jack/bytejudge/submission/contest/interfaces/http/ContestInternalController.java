package com.jack.bytejudge.submission.contest.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.InternalCallGuard;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.submission.contest.application.ContestSubmissionService;
import com.jack.bytejudge.submission.run.application.RunService;
import com.jack.bytejudge.submission.submission.domain.InvalidSubmissionException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Map;

/** Trusted internal contest admission, run, authority snapshot and controlled rejudge. */
@RestController
public final class ContestInternalController {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final InternalCallGuard guard;
    private final ContestSubmissionService contestSubmissions;
    private final RunService runs;
    private final String rejudgeCredential;

    public ContestInternalController(ContestSubmissionService contestSubmissions, RunService runs,
                                     InternalCallGuard contestGuard,
                                     @org.springframework.beans.factory.annotation.Value(
                                             "${byte-judge.internal.contest-fixture-credential}") String rejudgeCredential) {
        this.contestSubmissions = contestSubmissions;
        this.runs = runs;
        this.guard = contestGuard;
        this.rejudgeCredential = rejudgeCredential;
    }

    @PostMapping(value = "/internal/v1/contest-submissions",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Map<String, String>> accept(@RequestBody byte[] body, HttpServletRequest request) {
        require(request);
        JsonNode node = parse(body);
        var command = new ContestSubmissionService.AcceptCommand(
                positive(node, "contestId"), positive(node, "userId"),
                positive(node, "problemId"), (int) positive(node, "position"),
                positive(node, "versionId"), text(node, "language"),
                text(node, "environmentId"), text(node, "sourceCode"),
                text(node, "requestKey"), text(node, "scenario"),
                Instant.parse(text(node, "startAt")), Instant.parse(text(node, "endAt")));
        var accepted = contestSubmissions.accept(command);
        return ApiResponse.success(Map.of("submissionId", Long.toString(accepted.submissionId()),
                "acceptedAt", accepted.acceptedAt().toString(),
                "verifiedVersionId", Long.toString(accepted.verifiedVersionId())),
                RequestLogFilter.requestId(request));
    }

    @PostMapping(value = "/internal/v1/contest-runs",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Map<String, String>> run(@RequestBody byte[] body, HttpServletRequest request) {
        require(request);
        JsonNode node = parse(body);
        long runId = runs.submit(positive(node, "userId"), positive(node, "problemId"),
                text(node, "sourceCode"), text(node, "customInput"), text(node, "requestKey"));
        return ApiResponse.success(Map.of("runId", Long.toString(runId)),
                RequestLogFilter.requestId(request));
    }

    @GetMapping(value = "/internal/v1/contests/{contestId:\\d+}/submissions",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<ContestSubmissionService.Snapshot> snapshot(@PathVariable long contestId,
                                                             HttpServletRequest request) {
        require(request);
        return ApiResponse.success(contestSubmissions.snapshot(contestId),
                RequestLogFilter.requestId(request));
    }

    @PostMapping(value = "/internal/v1/contests/{contestId:\\d+}/submissions/{submissionId:\\d+}/rejudge",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Void> rejudge(@PathVariable long contestId, @PathVariable long submissionId,
                              @RequestBody byte[] body, HttpServletRequest request) {
        if (!(guard.accepts(request) || acceptsFixture(request))) {
            throw new AccessDeniedException("Internal credential required.");
        }
        JsonNode node = parse(body);
        if (!contestSubmissions.rejudge(contestId, submissionId, text(node, "verdict"))) {
            throw new InvalidSubmissionException("Rejudge target is not an official terminal submission.");
        }
        return ApiResponse.success(null, RequestLogFilter.requestId(request));
    }

    private boolean acceptsFixture(HttpServletRequest request) {
        String supplied = request.getHeader(InternalCallGuard.CREDENTIAL_HEADER);
        return "contest-fixture".equals(request.getHeader(InternalCallGuard.CALLER_HEADER))
                && supplied != null && MessageDigest.isEqual(
                        rejudgeCredential.getBytes(StandardCharsets.UTF_8),
                        supplied.getBytes(StandardCharsets.UTF_8));
    }

    private void require(HttpServletRequest request) {
        if (!guard.accepts(request)) {
            throw new AccessDeniedException("Internal credential required.");
        }
    }

    private static JsonNode parse(byte[] body) {
        try {
            JsonNode node = JSON.readTree(body);
            if (node == null || !node.isObject()) {
                throw new InvalidSubmissionException("Invalid internal body.");
            }
            return node;
        } catch (RuntimeException malformed) {
            throw new InvalidSubmissionException("Invalid internal body.");
        }
    }

    private static long positive(JsonNode node, String field) {
        String value = node.path(field).asString();
        if (!value.matches("[1-9][0-9]{0,18}")) {
            throw new InvalidSubmissionException("Invalid " + field + ".");
        }
        return Long.parseLong(value);
    }

    private static String text(JsonNode node, String field) {
        return node.path(field).asString();
    }
}
