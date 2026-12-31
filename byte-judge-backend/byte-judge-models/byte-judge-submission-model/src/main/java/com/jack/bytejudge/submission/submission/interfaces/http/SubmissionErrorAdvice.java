package com.jack.bytejudge.submission.submission.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiError;
import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.CommonErrorAdvice;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.submission.submission.domain.InvalidSubmissionException;
import com.jack.bytejudge.submission.submission.domain.RequestKeyConflictException;
import com.jack.bytejudge.submission.submission.domain.SubmissionAuthenticationException;
import com.jack.bytejudge.submission.submission.domain.SubmissionNotFoundException;
import com.jack.bytejudge.submission.submission.domain.VersionConflictException;
import com.jack.bytejudge.submission.submission.history.interfaces.http.PracticeStatusController.PracticeStatusAccessDeniedException;
import com.jack.bytejudge.submission.submission.history.interfaces.http.PracticeStatusController.PracticeStatusUnavailableException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Submission service error policy; framework errors use the shared adapter. */
@RestControllerAdvice
public final class SubmissionErrorAdvice extends CommonErrorAdvice {

    @ExceptionHandler({InvalidSubmissionException.class, IllegalArgumentException.class})
    ResponseEntity<ApiResponse<Void>> invalid(HttpServletRequest request, RuntimeException failure) {
        return respond(ApiError.INVALID_REQUEST, request, failure);
    }

    @ExceptionHandler(SubmissionAuthenticationException.class)
    ResponseEntity<ApiResponse<Void>> unauthenticated(HttpServletRequest request,
                                                      SubmissionAuthenticationException failure) {
        return respond(ApiError.NOT_AUTHENTICATED, request, failure);
    }

    /** Another user's row and a missing row are deliberately indistinguishable. */
    @ExceptionHandler(SubmissionNotFoundException.class)
    ResponseEntity<ApiResponse<Void>> missing(HttpServletRequest request,
                                              SubmissionNotFoundException failure) {
        return respond(ApiError.NOT_FOUND, request, failure);
    }

    /** Same requestKey with a different payload is a business conflict, not a server fault. */
    @ExceptionHandler({RequestKeyConflictException.class, VersionConflictException.class})
    ResponseEntity<ApiResponse<Void>> conflict(HttpServletRequest request, RuntimeException failure) {
        return respond(ApiError.VERSION_CONFLICT, request, failure);
    }

    @ExceptionHandler(PracticeStatusAccessDeniedException.class)
    ResponseEntity<ApiResponse<Void>> internalDenied(HttpServletRequest request,
                                                     PracticeStatusAccessDeniedException failure) {
        return respond(ApiError.ACCESS_DENIED, request, failure);
    }

    @ExceptionHandler(PracticeStatusUnavailableException.class)
    ResponseEntity<ApiResponse<Void>> internalUnavailable(HttpServletRequest request,
                                                          PracticeStatusUnavailableException failure) {
        return respond(ApiError.SYSTEM_UNAVAILABLE, request, failure);
    }

    /** Trusted contest admission failures carry their explicit business reason. */
    @ExceptionHandler(com.jack.bytejudge.submission.contest.domain.ContestSubmissionRejectedException.class)
    ResponseEntity<ApiResponse<java.util.Map<String, String>>> contestRejected(
            HttpServletRequest request,
            com.jack.bytejudge.submission.contest.domain.ContestSubmissionRejectedException failure) {
        ApiError error = switch (failure.reason()) {
            case "REGISTRATION_CLOSED", "PROBLEM_NOT_OPEN" -> ApiError.ACCESS_DENIED;
            default -> ApiError.INVALID_REQUEST;
        };
        return ResponseEntity.status(error.status()).body(ApiResponse.failure(error,
                java.util.Map.of("reason", failure.reason(), "detail", failure.getMessage()),
                RequestLogFilter.requestId(request)));
    }
}
