package com.jack.bytejudge.problem.publication.interfaces.http.controller;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.admin.application.AdminActor;
import com.jack.bytejudge.problem.admin.domain.AdminIdentityRequiredException;
import com.jack.bytejudge.problem.admin.domain.DraftValidationException;
import com.jack.bytejudge.problem.admin.interfaces.http.StrictDraftJson;
import com.jack.bytejudge.problem.publication.application.ProblemPublicationService;
import com.jack.bytejudge.problem.publication.application.command.PublishProblemCommand;
import com.jack.bytejudge.problem.publication.application.command.WithdrawProblemCommand;
import com.jack.bytejudge.problem.publication.interfaces.http.dto.PublishProblemRequest;
import com.jack.bytejudge.problem.publication.interfaces.http.dto.WithdrawProblemRequest;
import com.jack.bytejudge.problem.publication.interfaces.http.vo.PublicationView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Publication endpoints (FR-11, spec 004 D5). Kept in its own controller so the draft workbench
 * keeps one responsibility per file; authentication, administrator role, CSRF and live identity
 * revalidation are enforced by the service filter chain before this class runs.
 *
 * <p>Withdrawal is a {@code POST} to an explicit {@code /withdrawal} sub-resource rather than a
 * {@code DELETE}: it stops serving a version but never deletes it, and a {@code DELETE} verb here
 * would suggest the history is removable.
 */
@RestController
@RequestMapping("/api/v1/admin/problems/{problemId}/publication")
public final class AdminProblemPublicationController {
    private final ProblemPublicationService publications;

    public AdminProblemPublicationController(ProblemPublicationService publications) {
        this.publications = publications;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<PublicationView> publish(@PathVariable String problemId,
                                         @RequestBody byte[] rawBody,
                                         @AuthenticationPrincipal SessionIdentity identity,
                                         HttpServletRequest request) {
        PublishProblemRequest body = StrictDraftJson.read(rawBody, PublishProblemRequest.class);
        if (body.expectedRevision() == null || body.expectedRevision() < 0) {
            throw new DraftValidationException("expectedRevision is required.");
        }
        String requestId = RequestLogFilter.requestId(request);
        var published = publications.publish(new PublishProblemCommand(parseId(problemId),
                body.expectedRevision(), body.language(), body.environmentId(), actor(identity),
                requestId));
        return ApiResponse.success(PublicationView.of(published), requestId);
    }

    @PostMapping(value = "/withdrawal", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<PublicationView> withdraw(@PathVariable String problemId,
                                          @RequestBody byte[] rawBody,
                                          @AuthenticationPrincipal SessionIdentity identity,
                                          HttpServletRequest request) {
        WithdrawProblemRequest body = StrictDraftJson.read(rawBody, WithdrawProblemRequest.class);
        if (body.expectedRevision() == null || body.expectedRevision() < 0) {
            throw new DraftValidationException("expectedRevision is required.");
        }
        String requestId = RequestLogFilter.requestId(request);
        var withdrawn = publications.withdraw(new WithdrawProblemCommand(parseId(problemId),
                body.expectedRevision(), actor(identity), requestId));
        return ApiResponse.success(PublicationView.of(withdrawn), requestId);
    }

    @GetMapping
    ApiResponse<PublicationView> current(@PathVariable String problemId,
                                         HttpServletRequest request) {
        return ApiResponse.success(PublicationView.of(publications.current(parseId(problemId))),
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
