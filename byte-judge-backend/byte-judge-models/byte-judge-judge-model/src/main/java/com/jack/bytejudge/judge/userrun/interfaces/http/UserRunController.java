package com.jack.bytejudge.judge.userrun.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.judge.userrun.interfaces.http.UserRunGuard;
import com.jack.bytejudge.judge.execution.interfaces.http.InternalCallRejectedException;
import com.jack.bytejudge.judge.execution.interfaces.http.InternalRequestFilter;
import com.jack.bytejudge.judge.userrun.application.UserRunExecutionService;
import com.jack.bytejudge.judge.userrun.application.UserRunRequestMapper;
import com.jack.bytejudge.judge.userrun.domain.UserRunRequest;
import com.jack.bytejudge.judge.userrun.interfaces.http.dto.UserRunResultDto;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Separate internal contract for user runs. The frozen publish-validation endpoint is untouched:
 * this route has no expected output and returns stdout/stderr with truncation flags, never AC/WA.
 */
@RestController
public final class UserRunController {
    private final UserRunGuard guard;
    private final UserRunRequestMapper mapper;
    private final UserRunExecutionService executions;

    public UserRunController(UserRunGuard guard, UserRunRequestMapper mapper,
                             UserRunExecutionService executions) {
        this.guard = guard;
        this.mapper = mapper;
        this.executions = executions;
    }

    @PostMapping(value = "/internal/v1/user-runs", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<UserRunResultDto> execute(@RequestBody(required = false) byte[] rawBody,
                                          HttpServletRequest request) {
        String requestId = InternalRequestFilter.requestId(request);
        if (!guard.accepts(request)) {
            throw new InternalCallRejectedException();
        }
        UserRunRequest body = mapper.read(rawBody);
        return ApiResponse.success(UserRunResultDto.of(body.runId(), executions.execute(body)), requestId);
    }
}
