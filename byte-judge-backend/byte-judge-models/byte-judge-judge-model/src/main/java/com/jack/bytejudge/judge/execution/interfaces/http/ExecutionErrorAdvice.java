package com.jack.bytejudge.judge.execution.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiError;
import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.judge.execution.domain.ExecutionPayloadTooLargeException;
import com.jack.bytejudge.judge.execution.domain.InvalidExecutionRequestException;
import com.jack.bytejudge.judge.execution.domain.UnknownEnvironmentException;
import com.jack.bytejudge.judge.sandbox.SandboxException;
import com.jack.bytejudge.judge.userrun.domain.InvalidUserRunRequestException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps every failure of the execution endpoint onto the frozen error contract. The response never
 * carries a stack trace, an internal address or a sandbox excerpt: those go to the service log,
 * keyed by the request identifier the caller already has.
 */
@RestControllerAdvice
public final class ExecutionErrorAdvice {

    private static final Logger LOG = LoggerFactory.getLogger(ExecutionErrorAdvice.class);

    @ExceptionHandler(InternalCallRejectedException.class)
    ResponseEntity<ApiResponse<Void>> rejected(InternalCallRejectedException failure,
                                               HttpServletRequest request) {
        return answer(ApiError.NOT_AUTHENTICATED, request);
    }

    @ExceptionHandler({InvalidExecutionRequestException.class, UnknownEnvironmentException.class,
            InvalidUserRunRequestException.class})
    ResponseEntity<ApiResponse<Void>> invalid(RuntimeException failure, HttpServletRequest request) {
        LOG.info("execution request rejected: {}", failure.getMessage());
        return answer(ApiError.INVALID_REQUEST, request);
    }

    @ExceptionHandler(ExecutionPayloadTooLargeException.class)
    ResponseEntity<ApiResponse<Void>> tooLarge(ExecutionPayloadTooLargeException failure,
                                               HttpServletRequest request) {
        LOG.info("execution request too large: {}", failure.getMessage());
        return answer(ApiError.PAYLOAD_TOO_LARGE, request);
    }

    /** A sandbox that did not answer says nothing about the program: the whole execution is void. */
    @ExceptionHandler(SandboxException.class)
    ResponseEntity<ApiResponse<Void>> sandbox(SandboxException failure, HttpServletRequest request) {
        LOG.warn("sandbox call failed during execution: {}", failure.getMessage());
        return answer(ApiError.SYSTEM_UNAVAILABLE, request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiResponse<Void>> unexpected(Exception failure, HttpServletRequest request) {
        int status = failure instanceof ErrorResponse error
                ? error.getStatusCode().value() : ApiError.INTERNAL_ERROR.status();
        if (status >= 500) {
            LOG.error("unexpected execution failure", failure);
        }
        return answer(ApiError.forStatus(status), request);
    }

    private static ResponseEntity<ApiResponse<Void>> answer(ApiError error, HttpServletRequest request) {
        return ResponseEntity.status(error.status())
                .body(ApiResponse.failure(error, InternalRequestFilter.requestId(request)));
    }
}
