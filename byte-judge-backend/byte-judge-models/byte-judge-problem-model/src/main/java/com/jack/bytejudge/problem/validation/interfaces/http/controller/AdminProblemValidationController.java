package com.jack.bytejudge.problem.validation.interfaces.http.controller;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.admin.application.AdminActor;
import com.jack.bytejudge.problem.admin.domain.AdminIdentityRequiredException;
import com.jack.bytejudge.problem.admin.domain.DraftValidationException;
import com.jack.bytejudge.problem.admin.interfaces.http.StrictDraftJson;
import com.jack.bytejudge.problem.validation.application.ValidationService;
import com.jack.bytejudge.problem.validation.application.command.StartValidationCommand;
import com.jack.bytejudge.problem.validation.interfaces.http.dto.StartValidationRequest;
import com.jack.bytejudge.problem.validation.interfaces.http.vo.ValidationCaseListView;
import com.jack.bytejudge.problem.validation.interfaces.http.vo.ValidationInvalidationView;
import com.jack.bytejudge.problem.validation.interfaces.http.vo.ValidationLatestView;
import com.jack.bytejudge.problem.validation.interfaces.http.vo.ValidationRoundView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Validation endpoints (spec 004 D4). Identity, role, CSRF and revalidation are handled by the
 * problem service filter chain before this controller runs. */
@RestController
@RequestMapping("/api/v1/admin/problems/{problemId}/validation")
public final class AdminProblemValidationController {
    private final ValidationService validations;

    public AdminProblemValidationController(ValidationService validations) {
        this.validations = validations;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<ValidationLatestView> start(@PathVariable String problemId,
                                            @RequestBody byte[] rawBody,
                                            @AuthenticationPrincipal SessionIdentity identity,
                                            HttpServletRequest request) {
        StartValidationRequest body = StrictDraftJson.read(rawBody, StartValidationRequest.class);
        if (body.expectedRevision() == null || body.expectedRevision() < 0) {
            throw new DraftValidationException("expectedRevision is required.");
        }
        String requestId = RequestLogFilter.requestId(request);
        var started = validations.start(new StartValidationCommand(parseId(problemId),
                body.expectedRevision(), body.language(), body.environmentId(),
                actor(identity), requestId));
        return ApiResponse.success(ValidationLatestView.of(validations.latest(parseId(problemId))),
                requestId);
    }

    @GetMapping("/latest")
    ApiResponse<ValidationLatestView> latest(@PathVariable String problemId,
                                             HttpServletRequest request) {
        return ApiResponse.success(ValidationLatestView.of(validations.latest(parseId(problemId))),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/rounds/{roundId}")
    ApiResponse<ValidationRoundView> round(@PathVariable String problemId,
                                           @PathVariable String roundId,
                                           HttpServletRequest request) {
        return ApiResponse.success(ValidationRoundView.of(
                        validations.round(parseId(problemId), parseId(roundId))),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/rounds/{roundId}/cases")
    ApiResponse<ValidationCaseListView> cases(@PathVariable String problemId,
                                              @PathVariable String roundId,
                                              HttpServletRequest request) {
        return ApiResponse.success(ValidationCaseListView.of(
                        validations.cases(parseId(problemId), parseId(roundId))),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/invalidation")
    ApiResponse<ValidationInvalidationView> invalidation(@PathVariable String problemId,
                                                         HttpServletRequest request) {
        return ApiResponse.success(ValidationInvalidationView.of(
                        validations.invalidation(parseId(problemId))),
                RequestLogFilter.requestId(request));
    }

    private static AdminActor actor(SessionIdentity identity) {
        if (identity == null) {
            throw new AdminIdentityRequiredException();
        }
        return new AdminActor(identity.userId(), identity.account());
    }

    private static long parseId(String raw) {
        try {
            long id = Long.parseLong(raw);
            if (id <= 0) {
                throw new NumberFormatException();
            }
            return id;
        } catch (NumberFormatException invalid) {
            throw new DraftValidationException("Invalid identifier.");
        }
    }
}
