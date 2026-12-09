package com.jack.bytejudge.problem.program.interfaces.http.controller;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.admin.domain.AdminIdentityRequiredException;
import com.jack.bytejudge.problem.program.application.DraftProgramService;
import com.jack.bytejudge.problem.program.application.command.DeleteProgramCommand;
import com.jack.bytejudge.problem.program.application.command.RegisterProgramCommand;
import com.jack.bytejudge.problem.program.application.command.ReplaceProgramCommand;
import com.jack.bytejudge.problem.program.domain.InvalidProgramException;
import com.jack.bytejudge.problem.program.interfaces.http.vo.ProgramReceiptView;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

/**
 * Management endpoints for the FR-12 validation program. Authentication, administrator role, CSRF
 * and live identity revalidation are supplied by the service filter chain; this controller only
 * translates the protocol contract into use-case commands and never reads identity headers.
 */
@RestController
public final class DraftProgramController {
    private final DraftProgramService programs;

    public DraftProgramController(DraftProgramService programs) {
        this.programs = programs;
    }

    /** Registers the first program for a language; an occupied slot is an explicit rejection. */
    @PostMapping(value = "/api/v1/admin/problems/{problemId}/draft/program",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ApiResponse<ProgramReceiptView> upload(@PathVariable("problemId") long problemId,
                                           @RequestPart("file") MultipartFile file,
                                           @RequestParam("language") String language,
                                           @RequestParam("expectedRevision") long expectedRevision,
                                           @AuthenticationPrincipal SessionIdentity identity,
                                           HttpServletRequest request) {
        requireIdentity(identity);
        try (InputStream content = file.getInputStream()) {
            var receipt = programs.register(new RegisterProgramCommand(problemId, expectedRevision,
                    language, file.getSize(), file.getOriginalFilename(), content,
                    identity.userId(), identity.account(), RequestLogFilter.requestId(request)));
            return ApiResponse.success(ProgramReceiptView.of(receipt),
                    RequestLogFilter.requestId(request));
        } catch (IOException unreadable) {
            throw new InvalidProgramException("The uploaded program could not be read.");
        }
    }

    /** Replaces the content of an existing program; the language and its slot stay fixed. */
    @PutMapping(value = "/api/v1/admin/problems/{problemId}/draft/program",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ApiResponse<ProgramReceiptView> replace(@PathVariable("problemId") long problemId,
                                            @RequestPart("file") MultipartFile file,
                                            @RequestParam("language") String language,
                                            @RequestParam("expectedRevision") long expectedRevision,
                                            @AuthenticationPrincipal SessionIdentity identity,
                                            HttpServletRequest request) {
        requireIdentity(identity);
        try (InputStream content = file.getInputStream()) {
            var receipt = programs.replace(new ReplaceProgramCommand(problemId, expectedRevision,
                    language, file.getSize(), file.getOriginalFilename(), content,
                    identity.userId(), identity.account(), RequestLogFilter.requestId(request)));
            return ApiResponse.success(ProgramReceiptView.of(receipt),
                    RequestLogFilter.requestId(request));
        } catch (IOException unreadable) {
            throw new InvalidProgramException("The uploaded program could not be read.");
        }
    }

    /** Removes the Java 21 program and returns its metadata with the new draft revision. */
    @DeleteMapping("/api/v1/admin/problems/{problemId}/draft/program")
    ApiResponse<ProgramReceiptView> delete(@PathVariable("problemId") long problemId,
                                           @RequestParam("expectedRevision") long expectedRevision,
                                           @AuthenticationPrincipal SessionIdentity identity,
                                           HttpServletRequest request) {
        requireIdentity(identity);
        var deletion = programs.delete(new DeleteProgramCommand(problemId, expectedRevision,
                ValidationLanguage.JAVA_21.name(),
                identity.userId(), identity.account(), RequestLogFilter.requestId(request)));
        return ApiResponse.success(ProgramReceiptView.of(deletion),
                RequestLogFilter.requestId(request));
    }

    private static void requireIdentity(SessionIdentity identity) {
        if (identity == null) {
            throw new AdminIdentityRequiredException();
        }
    }
}
