package com.jack.bytejudge.contest.contest.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiError;
import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.CommonErrorAdvice;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** Explicit rejection reasons in the error envelope, so callers and tests assert why, not just status. */
@RestControllerAdvice
public final class ContestErrorAdvice extends CommonErrorAdvice {

    @ExceptionHandler(ContestRejectedException.class)
    ResponseEntity<ApiResponse<Map<String, String>>> rejected(HttpServletRequest request,
                                                               ContestRejectedException failure) {
        ApiError error = switch (failure.reason()) {
            case NOT_FOUND, NOT_PUBLISHED -> ApiError.NOT_FOUND;
            case WITHDRAWN, NOT_REGISTERED, REGISTRATION_CLOSED, PROBLEM_NOT_OPEN,
                 SCHEDULE_INVALID, FIXTURE_DISABLED -> ApiError.ACCESS_DENIED;
            case VERSION_CONFLICT, INVALID_SUBMISSION -> ApiError.INVALID_REQUEST;
            case RESULT_UNAVAILABLE -> ApiError.SYSTEM_UNAVAILABLE;
        };
        return ResponseEntity.status(error.status()).body(ApiResponse.failure(error,
                Map.of("reason", failure.reason().name(), "detail", failure.getMessage()),
                RequestLogFilter.requestId(request)));
    }
}
