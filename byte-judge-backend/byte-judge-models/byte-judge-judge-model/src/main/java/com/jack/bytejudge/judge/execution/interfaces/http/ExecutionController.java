package com.jack.bytejudge.judge.execution.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.judge.execution.application.ExecutionRequestMapper;
import com.jack.bytejudge.judge.execution.application.ValidationExecutionService;
import com.jack.bytejudge.judge.execution.domain.ExecutionOutcome;
import com.jack.bytejudge.judge.execution.domain.ExecutionRequest;
import com.jack.bytejudge.judge.execution.interfaces.http.dto.ExecutionResultDto;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The internal execution endpoint (contract: {@code docs/backend/judge-execution-api.md}).
 *
 * <p>The body is taken as raw bytes so its size can be bounded before any parsing happens and so the
 * strict reader owns the whole decode. Authentication is checked before the body is read: an
 * unauthenticated caller learns nothing about the request format.
 */
@RestController
public final class ExecutionController {

    private final InternalCallGuard guard;
    private final ExecutionRequestMapper mapper;
    private final ValidationExecutionService executions;

    public ExecutionController(InternalCallGuard guard, ExecutionRequestMapper mapper,
                               ValidationExecutionService executions) {
        this.guard = guard;
        this.mapper = mapper;
        this.executions = executions;
    }

    @PostMapping(value = "/internal/v1/executions", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<ExecutionResultDto> execute(@RequestBody(required = false) byte[] rawBody,
                                            HttpServletRequest request) {
        String requestId = InternalRequestFilter.requestId(request);
        if (!guard.accepts(request)) {
            throw new InternalCallRejectedException();
        }
        ExecutionRequest executionRequest = mapper.read(rawBody);
        ExecutionOutcome outcome = executions.execute(executionRequest);
        return ApiResponse.success(ExecutionResultDto.of(executionRequest.roundId(), outcome), requestId);
    }
}
