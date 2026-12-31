package com.jack.bytejudge.submission.submission.history.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.submission.submission.history.application.PracticeStatusService;
import com.jack.bytejudge.submission.submission.history.interfaces.http.dto.PracticeStatusQueryRequest;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** Internal, credential-guarded source of truth for C-side personal practice status. */
@RestController
public final class PracticeStatusController {
    private final PracticeStatusGuard guard;
    private final PracticeStatusService statuses;

    public PracticeStatusController(PracticeStatusGuard guard, PracticeStatusService statuses) {
        this.guard = guard;
        this.statuses = statuses;
    }

    @PostMapping(value = "/internal/v1/practice-status",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Map<String, String>> query(@RequestBody byte[] rawBody, HttpServletRequest request) {
        if (!guard.accepts(request)) {
            throw new PracticeStatusAccessDeniedException();
        }
        PracticeStatusQueryRequest body = PracticeStatusQueryRequest.parse(rawBody);
        Map<String, String> result = new LinkedHashMap<>();
        try {
            for (String id : body.problemIds()) {
                result.put(id, statuses.status(body.userId(), Long.parseLong(id)).name());
            }
        } catch (RuntimeException failure) {
            // A failed query is unknown, never UNTRIED.
            throw new PracticeStatusUnavailableException();
        }
        return ApiResponse.success(result, RequestLogFilter.requestId(request));
    }

    public static final class PracticeStatusAccessDeniedException extends RuntimeException { }
    public static final class PracticeStatusUnavailableException extends RuntimeException { }
}
