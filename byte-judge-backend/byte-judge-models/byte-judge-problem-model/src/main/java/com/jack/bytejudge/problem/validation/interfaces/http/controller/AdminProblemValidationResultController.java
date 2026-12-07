package com.jack.bytejudge.problem.validation.interfaces.http.controller;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.admin.application.AdminActor;
import com.jack.bytejudge.problem.admin.domain.AdminIdentityRequiredException;
import com.jack.bytejudge.problem.admin.domain.DraftValidationException;
import com.jack.bytejudge.problem.admin.interfaces.http.StrictDraftJson;
import com.jack.bytejudge.problem.validation.application.ValidationService;
import com.jack.bytejudge.problem.validation.application.command.WriteValidationResultCommand;
import com.jack.bytejudge.problem.validation.interfaces.http.dto.WriteValidationResultRequest;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal/test write-back endpoint. THE CONTROLLER DOES NOT EXIST unless the result endpoint is
 * explicitly enabled; the property defaults to false, and when enabled the normal admin session,
 * CSRF and live revalidation filters still apply. Production execution uses an internal port later.
 */
@RestController
@RequestMapping("/api/v1/admin/problems/{problemId}/validation")
@ConditionalOnProperty(name = "byte-judge.validation.result-endpoint-enabled",
        havingValue = "true", matchIfMissing = false)
public final class AdminProblemValidationResultController {
    private final ValidationService validations;

    public AdminProblemValidationResultController(ValidationService validations) {
        this.validations = validations;
    }

    @PutMapping(value = "/rounds/{roundId}/result", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Void> result(@PathVariable String problemId,
                             @PathVariable String roundId,
                             @RequestBody byte[] rawBody,
                             @AuthenticationPrincipal SessionIdentity identity,
                             HttpServletRequest request) {
        WriteValidationResultRequest body = StrictDraftJson.read(rawBody,
                WriteValidationResultRequest.class);
        if (identity == null) {
            throw new AdminIdentityRequiredException();
        }
        if (body.language() == null || body.environmentId() == null) {
            throw new DraftValidationException("language and environmentId are required.");
        }
        AdminActor actor = new AdminActor(identity.userId(), identity.account());
        validations.writeResult(new WriteValidationResultCommand(parseId(problemId),
                parseId(roundId), body.language(), body.environmentId(),
                body.executionFailureReason(), body.cases(), actor,
                RequestLogFilter.requestId(request)));
        return ApiResponse.success(null, RequestLogFilter.requestId(request));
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
