package com.jack.bytejudge.problem.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiError;
import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.CommonErrorAdvice;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.executionmaterial.interfaces.http.ExecutionMaterialController.MaterialAccessDeniedException;
import com.jack.bytejudge.problem.executionmaterial.interfaces.http.ExecutionMaterialController.MaterialNotFoundException;
import com.jack.bytejudge.problem.access.domain.ProblemNotAccessibleException;
import com.jack.bytejudge.problem.access.domain.PracticeStatusUnavailableException;
import com.jack.bytejudge.problem.access.interfaces.http.historical.HistoricalProblemController.HistoricalAccessDeniedException;
import com.jack.bytejudge.problem.admin.application.DraftVersionConflictException;
import com.jack.bytejudge.problem.admin.domain.AdminIdentityRequiredException;
import com.jack.bytejudge.problem.admin.domain.DraftValidationException;
import com.jack.bytejudge.problem.admin.domain.IdentityAccessDeniedException;
import com.jack.bytejudge.problem.admin.domain.ProblemNotDeletableException;
import com.jack.bytejudge.problem.admin.domain.ProblemNotFoundException;
import com.jack.bytejudge.problem.admin.interfaces.http.vo.ProblemDetailView;
import com.jack.bytejudge.problem.artifact.application.port.DraftArtifactSeam;
import com.jack.bytejudge.problem.artifact.domain.ArtifactGroupLimitException;
import com.jack.bytejudge.problem.artifact.domain.ArtifactNotFoundException;
import com.jack.bytejudge.problem.artifact.domain.ArtifactSlotOccupiedException;
import com.jack.bytejudge.problem.artifact.domain.ArtifactStorageException;
import com.jack.bytejudge.problem.artifact.domain.ArtifactTooLargeException;
import com.jack.bytejudge.problem.artifact.domain.InvalidArtifactException;
import com.jack.bytejudge.problem.program.domain.InvalidProgramException;
import com.jack.bytejudge.problem.program.domain.ProgramNotFoundException;
import com.jack.bytejudge.problem.program.domain.ProgramSlotOccupiedException;
import com.jack.bytejudge.problem.program.domain.ProgramTooLargeException;
import com.jack.bytejudge.problem.publication.domain.ProblemNotWithdrawableException;
import com.jack.bytejudge.problem.publication.domain.PublishGateException;
import com.jack.bytejudge.problem.publication.interfaces.http.vo.PublicationConflictView;
import com.jack.bytejudge.problem.validation.domain.InvalidValidationResultException;
import com.jack.bytejudge.problem.validation.domain.ValidationProgramMissingException;
import com.jack.bytejudge.problem.validation.domain.ValidationRoundNotFoundException;
import com.jack.bytejudge.problem.validation.domain.ValidationVersionConflictException;
import com.jack.bytejudge.problem.validation.interfaces.http.vo.ValidationConflictView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * Problem-service error exit. It extends the shared MVC fallback so framework errors keep the
 * frozen response shape, and adds the artifact and draft-specific classifications. There is
 * exactly one global advice bean in this service; services with their own controllers must extend
 * or amend this class rather than adding a second catch-all.
 */
@RestControllerAdvice
public final class ProblemErrorAdvice extends CommonErrorAdvice {

    @ExceptionHandler(AdminIdentityRequiredException.class)
    ResponseEntity<ApiResponse<Void>> identityRequired(HttpServletRequest request,
                                                       AdminIdentityRequiredException failure) {
        return respond(ApiError.NOT_AUTHENTICATED, request, failure);
    }

    @ExceptionHandler(IdentityAccessDeniedException.class)
    ResponseEntity<ApiResponse<Void>> identityDenied(HttpServletRequest request,
                                                     IdentityAccessDeniedException failure) {
        return respond(ApiError.ACCESS_DENIED, request, failure);
    }

    @ExceptionHandler(DraftValidationException.class)
    ResponseEntity<ApiResponse<Void>> invalidDraft(HttpServletRequest request,
                                                   DraftValidationException failure) {
        return respond(ApiError.INVALID_REQUEST, request, failure);
    }

    @ExceptionHandler(ProblemNotFoundException.class)
    ResponseEntity<ApiResponse<Void>> missingProblem(HttpServletRequest request,
                                                     ProblemNotFoundException failure) {
        return respond(ApiError.NOT_FOUND, request, failure);
    }

    /** Internal execution-material reads never explain why a version is unavailable. */
    @ExceptionHandler(MaterialAccessDeniedException.class)
    ResponseEntity<ApiResponse<Void>> materialDenied(HttpServletRequest request) {
        return respond(ApiError.NOT_AUTHENTICATED, request);
    }

    @ExceptionHandler(MaterialNotFoundException.class)
    ResponseEntity<ApiResponse<Void>> materialMissing(HttpServletRequest request) {
        return respond(ApiError.NOT_FOUND, request);
    }

    /** Public reads never distinguish missing, withdrawn or unreadable versions. */
    @ExceptionHandler(ProblemNotAccessibleException.class)
    ResponseEntity<ApiResponse<Void>> inaccessibleProblem(HttpServletRequest request,
                                                           ProblemNotAccessibleException failure) {
        return respond(ApiError.NOT_FOUND, request, failure);
    }

    @ExceptionHandler(PracticeStatusUnavailableException.class)
    ResponseEntity<ApiResponse<Void>> practiceStatusUnavailable(HttpServletRequest request,
                                                                PracticeStatusUnavailableException failure) {
        return respond(ApiError.SYSTEM_UNAVAILABLE, request, failure);
    }

    @ExceptionHandler(HistoricalAccessDeniedException.class)
    ResponseEntity<ApiResponse<Void>> historicalDenied(HttpServletRequest request,
                                                       HistoricalAccessDeniedException failure) {
        return respond(ApiError.ACCESS_DENIED, request, failure);
    }

    @ExceptionHandler(ProblemNotDeletableException.class)
    ResponseEntity<ApiResponse<Void>> notDeletable(HttpServletRequest request,
                                                   ProblemNotDeletableException failure) {
        return respond(ApiError.INVALID_REQUEST, request, failure);
    }

    /**
     * Save conflicts echo the current draft, in the same flat detail shape as a successful GET, so
     * the administrator can rebase the edit (D3). This is the one error body with data, so it
     * cannot use the shared {@code respond} helper.
     */
    @ExceptionHandler(DraftVersionConflictException.class)
    ResponseEntity<ApiResponse<ProblemDetailView>> draftConflict(
            HttpServletRequest request, DraftVersionConflictException failure) {
        return ResponseEntity.status(ApiError.VERSION_CONFLICT.status())
                .body(ApiResponse.failure(ApiError.VERSION_CONFLICT,
                        ProblemDetailView.from(failure.current()),
                        RequestLogFilter.requestId(request)));
    }

    /** A required persistence read/write could not complete; protected work must not look successful. */
    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ApiResponse<Void>> storageUnavailable(HttpServletRequest request,
                                                         DataAccessException failure) {
        return respond(ApiError.SYSTEM_UNAVAILABLE, request, failure);
    }

    @ExceptionHandler(InvalidValidationResultException.class)
    ResponseEntity<ApiResponse<Void>> invalidValidationResult(HttpServletRequest request,
                                                               InvalidValidationResultException failure) {
        return respond(ApiError.INVALID_REQUEST, request, failure);
    }

    @ExceptionHandler(ValidationRoundNotFoundException.class)
    ResponseEntity<ApiResponse<Void>> missingValidationRound(HttpServletRequest request,
                                                              ValidationRoundNotFoundException failure) {
        return respond(ApiError.NOT_FOUND, request, failure);
    }

    @ExceptionHandler(ValidationVersionConflictException.class)
    ResponseEntity<ApiResponse<ValidationConflictView>> validationConflict(
            HttpServletRequest request, ValidationVersionConflictException failure) {
        return ResponseEntity.status(ApiError.VERSION_CONFLICT.status())
                .body(ApiResponse.failure(ApiError.VERSION_CONFLICT,
                        new ValidationConflictView(failure.currentRevision(),
                                failure.currentContentDigest()),
                        RequestLogFilter.requestId(request)));
    }

    /**
     * The publish gate's refusal. It reuses the frozen {@code 40910} code from the validation
     * conflict and carries the same echo (current revision + fingerprint) plus the failing clause,
     * so the client can re-read the draft instead of guessing which comparison failed.
     */
    @ExceptionHandler(PublishGateException.class)
    ResponseEntity<ApiResponse<PublicationConflictView>> publicationConflict(
            HttpServletRequest request, PublishGateException failure) {
        return ResponseEntity.status(ApiError.VERSION_CONFLICT.status())
                .body(ApiResponse.failure(ApiError.VERSION_CONFLICT,
                        new PublicationConflictView(failure.reason().name(),
                                failure.currentRevision(), failure.currentContentDigest()),
                        RequestLogFilter.requestId(request)));
    }

    /** Withdrawing something that is not being served is a client error, not a server fault. */
    @ExceptionHandler(ProblemNotWithdrawableException.class)
    ResponseEntity<ApiResponse<Void>> notWithdrawable(HttpServletRequest request,
                                                     ProblemNotWithdrawableException failure) {
        return respond(ApiError.INVALID_REQUEST, request, failure);
    }

    /** Both subclasses are more specific than InvalidArtifactException; Spring picks these first. */
    @ExceptionHandler(ArtifactTooLargeException.class)
    ResponseEntity<ApiResponse<Void>> artifactTooLarge(HttpServletRequest request,
                                                       ArtifactTooLargeException failure) {
        return respond(ApiError.PAYLOAD_TOO_LARGE, request, failure);
    }

    @ExceptionHandler(ArtifactGroupLimitException.class)
    ResponseEntity<ApiResponse<Void>> artifactGroupLimit(HttpServletRequest request,
                                                         ArtifactGroupLimitException failure) {
        return respond(ApiError.ARTIFACT_GROUP_LIMIT_EXCEEDED, request, failure);
    }

    @ExceptionHandler(InvalidArtifactException.class)
    ResponseEntity<ApiResponse<Void>> invalidArtifact(HttpServletRequest request,
                                                      InvalidArtifactException failure) {
        return respond(ApiError.INVALID_REQUEST, request, failure);
    }

    @ExceptionHandler(ArtifactSlotOccupiedException.class)
    ResponseEntity<ApiResponse<Void>> occupiedSlot(HttpServletRequest request,
                                                   ArtifactSlotOccupiedException failure) {
        return respond(ApiError.INVALID_REQUEST, request, failure);
    }

    @ExceptionHandler(ArtifactNotFoundException.class)
    ResponseEntity<ApiResponse<Void>> missingArtifact(HttpServletRequest request,
                                                      ArtifactNotFoundException failure) {
        return respond(ApiError.NOT_FOUND, request, failure);
    }

    @ExceptionHandler(ArtifactStorageException.class)
    ResponseEntity<ApiResponse<Void>> storageFailure(HttpServletRequest request,
                                                     ArtifactStorageException failure) {
        return respond(ApiError.SYSTEM_UNAVAILABLE, request, failure);
    }

    /** A program over the single-file bound is the same 413 category as an oversize test-data file. */
    @ExceptionHandler(ProgramTooLargeException.class)
    ResponseEntity<ApiResponse<Void>> programTooLarge(HttpServletRequest request,
                                                     ProgramTooLargeException failure) {
        return respond(ApiError.PAYLOAD_TOO_LARGE, request, failure);
    }

    /** Handles the parent of ProgramTooLargeException; Spring picks the subclass handler first. */
    @ExceptionHandler(InvalidProgramException.class)
    ResponseEntity<ApiResponse<Void>> invalidProgram(HttpServletRequest request,
                                                    InvalidProgramException failure) {
        return respond(ApiError.INVALID_REQUEST, request, failure);
    }

    @ExceptionHandler(ProgramSlotOccupiedException.class)
    ResponseEntity<ApiResponse<Void>> occupiedProgramSlot(HttpServletRequest request,
                                                          ProgramSlotOccupiedException failure) {
        return respond(ApiError.INVALID_REQUEST, request, failure);
    }

    @ExceptionHandler(ProgramNotFoundException.class)
    ResponseEntity<ApiResponse<Void>> missingProgram(HttpServletRequest request,
                                                    ProgramNotFoundException failure) {
        return respond(ApiError.NOT_FOUND, request, failure);
    }

    /** Starting a validation without the language's program is a client error, not a server fault. */
    @ExceptionHandler(ValidationProgramMissingException.class)
    ResponseEntity<ApiResponse<Void>> validationProgramMissing(
            HttpServletRequest request, ValidationProgramMissingException failure) {
        return respond(ApiError.VALIDATION_PROGRAM_REQUIRED, request, failure);
    }

    @ExceptionHandler(DraftArtifactSeam.DraftNotFoundException.class)
    ResponseEntity<ApiResponse<Void>> missingDraft(HttpServletRequest request,
                                                   DraftArtifactSeam.DraftNotFoundException failure) {
        return respond(ApiError.NOT_FOUND, request, failure);
    }

    @ExceptionHandler(DraftArtifactSeam.RevisionConflictException.class)
    ResponseEntity<ApiResponse<Void>> revisionConflict(HttpServletRequest request,
                                                       DraftArtifactSeam.RevisionConflictException failure) {
        return respond(ApiError.VERSION_CONFLICT, request, failure);
    }

    /** Container-level multipart limits and malformed multipart bodies are client errors. */
    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ApiResponse<Void>> multipart(HttpServletRequest request, MultipartException failure) {
        return respond(ApiError.INVALID_REQUEST, request, failure);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    ResponseEntity<ApiResponse<Void>> missingPart(HttpServletRequest request,
                                                  MissingServletRequestPartException failure) {
        return respond(ApiError.INVALID_REQUEST, request, failure);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<ApiResponse<Void>> missingParameter(HttpServletRequest request,
                                                       MissingServletRequestParameterException failure) {
        return respond(ApiError.INVALID_REQUEST, request, failure);
    }
}
