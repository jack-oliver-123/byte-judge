package com.jack.bytejudge.problem.artifact.interfaces.http.controller;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.admin.domain.DraftValidationException;
import com.jack.bytejudge.problem.admin.interfaces.http.StrictDraftJson;
import com.jack.bytejudge.problem.artifact.application.ArtifactMaintenanceService;
import com.jack.bytejudge.problem.artifact.application.ArtifactRegistrationService;
import com.jack.bytejudge.problem.artifact.application.command.DeleteArtifactCommand;
import com.jack.bytejudge.problem.artifact.application.command.ReorderArtifactsCommand;
import com.jack.bytejudge.problem.artifact.application.command.ReplaceArtifactCommand;
import com.jack.bytejudge.problem.artifact.application.command.UploadArtifactCommand;
import com.jack.bytejudge.problem.artifact.domain.InvalidArtifactException;
import com.jack.bytejudge.problem.artifact.interfaces.http.dto.ReorderArtifactsRequest;
import com.jack.bytejudge.problem.artifact.interfaces.http.dto.ReplaceArtifactRequest;
import com.jack.bytejudge.problem.artifact.interfaces.http.dto.UploadArtifactRequest;
import com.jack.bytejudge.problem.artifact.interfaces.http.vo.ArtifactChangeView;
import com.jack.bytejudge.problem.artifact.interfaces.http.vo.ArtifactDeletionView;
import com.jack.bytejudge.problem.artifact.interfaces.http.vo.ArtifactReorderView;
import com.jack.bytejudge.problem.artifact.interfaces.http.vo.ArtifactView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

/**
 * Management endpoints for test-data files. Authentication, administrator role, CSRF and live
 * identity revalidation are supplied by the service filter chain; this controller only translates
 * the protocol contract into use-case commands.
 */
@RestController
public final class ArtifactController {
    private final ArtifactRegistrationService registrations;
    private final ArtifactMaintenanceService maintenance;

    public ArtifactController(ArtifactRegistrationService registrations,
                              ArtifactMaintenanceService maintenance) {
        this.registrations = registrations;
        this.maintenance = maintenance;
    }

    @PostMapping(value = "/api/v1/admin/problems/{problemId}/draft/artifacts",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ApiResponse<ArtifactView> upload(@PathVariable("problemId") long problemId,
                                     @RequestPart("file") MultipartFile file,
                                     @RequestParam("kind") String kind,
                                     @RequestParam("caseOrder") int caseOrder,
                                     @RequestParam("displayOrder") int displayOrder,
                                     @RequestParam("expectedRevision") long expectedRevision,
                                     @AuthenticationPrincipal SessionIdentity identity,
                                     HttpServletRequest request) {
        UploadArtifactRequest upload = new UploadArtifactRequest(file, kind, caseOrder,
                displayOrder, expectedRevision);
        try (InputStream content = upload.file().getInputStream()) {
            var registration = registrations.register(new UploadArtifactCommand(problemId,
                    upload.expectedRevision(), upload.kind(), upload.caseOrder(), upload.displayOrder(),
                    upload.file().getSize(), upload.file().getOriginalFilename(), content,
                    identity.userId(), identity.account(), RequestLogFilter.requestId(request)));
            return ApiResponse.success(ArtifactView.of(registration),
                    RequestLogFilter.requestId(request));
        } catch (IOException unreadable) {
            throw new InvalidArtifactException("The uploaded content could not be read.");
        }
    }

    /**
     * Replaces the file of one existing slot. The slot identity and display order stay fixed, so a
     * replacement cannot silently move data between groups.
     */
    @PutMapping(value = "/api/v1/admin/problems/{problemId}/draft/artifacts/{artifactId}",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ApiResponse<ArtifactChangeView> replace(@PathVariable("problemId") long problemId,
                                            @PathVariable("artifactId") String artifactId,
                                            @RequestPart("file") MultipartFile file,
                                            @RequestParam("expectedRevision") long expectedRevision,
                                            @AuthenticationPrincipal SessionIdentity identity,
                                            HttpServletRequest request) {
        ReplaceArtifactRequest replacement = new ReplaceArtifactRequest(file, expectedRevision);
        try (InputStream content = replacement.file().getInputStream()) {
            var change = maintenance.replace(new ReplaceArtifactCommand(problemId,
                    parseArtifactId(artifactId), replacement.expectedRevision(),
                    replacement.file().getSize(), replacement.file().getOriginalFilename(), content,
                    identity.userId(), identity.account(), RequestLogFilter.requestId(request)));
            return ApiResponse.success(ArtifactChangeView.of(change),
                    RequestLogFilter.requestId(request));
        } catch (IOException unreadable) {
            throw new InvalidArtifactException("The uploaded content could not be read.");
        }
    }

    /** Physically removes one slot so the same slot can be registered again. */
    @DeleteMapping("/api/v1/admin/problems/{problemId}/draft/artifacts/{artifactId}")
    ApiResponse<ArtifactDeletionView> delete(@PathVariable("problemId") long problemId,
                                             @PathVariable("artifactId") String artifactId,
                                             @RequestParam long expectedRevision,
                                             @AuthenticationPrincipal SessionIdentity identity,
                                             HttpServletRequest request) {
        var deletion = maintenance.delete(new DeleteArtifactCommand(problemId,
                parseArtifactId(artifactId), expectedRevision, identity.userId(),
                identity.account(), RequestLogFilter.requestId(request)));
        return ApiResponse.success(ArtifactDeletionView.of(deletion),
                RequestLogFilter.requestId(request));
    }

    /** Sets display order for the named manifests in one atomic revision bump. */
    @PatchMapping(value = "/api/v1/admin/problems/{problemId}/draft/artifacts",
            consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<ArtifactReorderView> reorder(@PathVariable("problemId") long problemId,
                                             @RequestBody byte[] rawBody,
                                             @AuthenticationPrincipal SessionIdentity identity,
                                             HttpServletRequest request) {
        ReorderArtifactsRequest body = StrictDraftJson.read(rawBody, ReorderArtifactsRequest.class);
        if (body.expectedRevision() == null || body.expectedRevision() < 0) {
            throw new DraftValidationException("expectedRevision is required.");
        }
        var reorder = maintenance.reorder(new ReorderArtifactsCommand(problemId,
                body.expectedRevision(),
                body.items() == null ? null : body.items().stream()
                        .map(item -> new ReorderArtifactsCommand.Item(item.artifactId(),
                                item.displayOrder()))
                        .toList(),
                identity.userId(), identity.account(), RequestLogFilter.requestId(request)));
        return ApiResponse.success(ArtifactReorderView.of(reorder),
                RequestLogFilter.requestId(request));
    }

    private static long parseArtifactId(String raw) {
        try {
            long id = Long.parseLong(raw);
            if (id <= 0) {
                throw new NumberFormatException();
            }
            return id;
        } catch (NumberFormatException invalid) {
            throw new InvalidArtifactException("Invalid test-data identifier.");
        }
    }
}
