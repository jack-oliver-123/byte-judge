package com.jack.bytejudge.problem.program.application;

import com.jack.bytejudge.problem.admin.domain.DraftValidationException;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.application.port.DraftArtifactSeam;
import com.jack.bytejudge.problem.artifact.application.port.RevisionCheckedDraftMutation;
import com.jack.bytejudge.problem.artifact.domain.ArtifactStorageException;
import com.jack.bytejudge.problem.artifact.domain.ArtifactTooLargeException;
import com.jack.bytejudge.problem.artifact.domain.InvalidArtifactException;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEvent;
import com.jack.bytejudge.problem.program.application.command.DeleteProgramCommand;
import com.jack.bytejudge.problem.program.application.command.RegisterProgramCommand;
import com.jack.bytejudge.problem.program.application.command.ReplaceProgramCommand;
import com.jack.bytejudge.problem.program.application.result.ProgramReceipt;
import com.jack.bytejudge.problem.program.domain.InvalidProgramException;
import com.jack.bytejudge.problem.program.domain.ProgramNotFoundException;
import com.jack.bytejudge.problem.program.domain.ProgramRules;
import com.jack.bytejudge.problem.program.domain.ProgramSlotOccupiedException;
import com.jack.bytejudge.problem.program.domain.ProgramTooLargeException;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;

import java.util.function.Supplier;

/**
 * FR-12's validation-program management: register the program for a language, replace its content
 * and delete it.
 *
 * <p>All three use cases run the shared {@link RevisionCheckedDraftMutation} protocol, so the draft
 * row lock, the row change, the CAS revision advance, validation invalidation and the success audit
 * commit together, and every accepted write advances the revision by exactly one. The bytes are
 * stored on the shared content-addressed volume <em>before</em> the transaction starts: a failure
 * rolls the row and revision back together and leaves one unreferenced object, which this slice
 * does not garbage-collect.
 *
 * <p>The program body is the same kind of object as a test-data file (digest, size, display name),
 * so it reuses the existing store instead of a second implementation. Rejections are audited after
 * the failing operation has unwound, because a transaction rollback would otherwise take the
 * rejection fact with it; auditing is best-effort and never replaces the original failure.
 */
public final class DraftProgramService {
    private final ArtifactStore store;
    private final DraftProgramRepository programs;
    private final RevisionCheckedDraftMutation mutations;
    private final ProblemAudit audit;

    public DraftProgramService(ArtifactStore store, DraftProgramRepository programs,
                               RevisionCheckedDraftMutation mutations, ProblemAudit audit) {
        this.store = store;
        this.programs = programs;
        this.mutations = mutations;
        this.audit = audit;
    }

    public ProgramReceipt register(RegisterProgramCommand command) {
        return guarded(ProblemAuditEvent.PROGRAM_UPLOAD, command.problemId(), command.operatorId(),
                command.operatorAccount(), command.requestId(), () -> registerOrThrow(command));
    }

    public ProgramReceipt replace(ReplaceProgramCommand command) {
        return guarded(ProblemAuditEvent.PROGRAM_REPLACE, command.problemId(), command.operatorId(),
                command.operatorAccount(), command.requestId(), () -> replaceOrThrow(command));
    }

    public ProgramReceipt delete(DeleteProgramCommand command) {
        return guarded(ProblemAuditEvent.PROGRAM_DELETE, command.problemId(), command.operatorId(),
                command.operatorAccount(), command.requestId(), () -> deleteOrThrow(command));
    }

    private ProgramReceipt registerOrThrow(RegisterProgramCommand command) {
        ValidationLanguage language = ValidationLanguage.parse(command.language());
        ProgramRules.validateExpectedRevision(command.expectedRevision());
        ProgramRules.validateDeclaredSize(command.declaredSize());
        String fileName = ProgramRules.safeFileName(command.fileName());

        ArtifactStore.StoredArtifact stored = store.store(command.content());

        return mutations.execute(new RevisionCheckedDraftMutation.Command(
                command.problemId(), command.expectedRevision(), command.operatorId(),
                command.operatorAccount(), command.requestId(), "PROGRAM_UPLOAD",
                () -> ProblemAuditEntry.programUploaded(command.operatorId(),
                        command.operatorAccount(), command.problemId(), command.requestId())),
                draftId -> {
                    // The unique key is the final arbiter of a lost race; this pre-check keeps the
                    // ordinary case an explicit rejection instead of a duplicate-key failure.
                    if (programs.find(draftId, language).isPresent()) {
                        throw new ProgramSlotOccupiedException();
                    }
                    programs.insert(new DraftProgramRepository.NewProgram(draftId, language,
                            stored.contentDigest(), stored.byteSize(), fileName,
                            command.operatorId()));
                    return receipt(language, stored, fileName, command.expectedRevision() + 1);
                });
    }

    private ProgramReceipt replaceOrThrow(ReplaceProgramCommand command) {
        ValidationLanguage language = ValidationLanguage.parse(command.language());
        ProgramRules.validateExpectedRevision(command.expectedRevision());
        ProgramRules.validateDeclaredSize(command.declaredSize());
        String fileName = ProgramRules.safeFileName(command.fileName());

        ArtifactStore.StoredArtifact stored = store.store(command.content());

        return mutations.execute(new RevisionCheckedDraftMutation.Command(
                command.problemId(), command.expectedRevision(), command.operatorId(),
                command.operatorAccount(), command.requestId(), "PROGRAM_REPLACE",
                () -> ProblemAuditEntry.programReplaced(command.operatorId(),
                        command.operatorAccount(), command.problemId(), command.requestId())),
                draftId -> {
                    if (!programs.replaceContent(draftId, language, stored.contentDigest(),
                            stored.byteSize(), fileName, command.operatorId())) {
                        throw new ProgramNotFoundException();
                    }
                    return receipt(language, stored, fileName, command.expectedRevision() + 1);
                });
    }

    private ProgramReceipt deleteOrThrow(DeleteProgramCommand command) {
        ValidationLanguage language = ValidationLanguage.parse(command.language());
        ProgramRules.validateExpectedRevision(command.expectedRevision());

        return mutations.execute(new RevisionCheckedDraftMutation.Command(
                command.problemId(), command.expectedRevision(), command.operatorId(),
                command.operatorAccount(), command.requestId(), "PROGRAM_DELETE",
                () -> ProblemAuditEntry.programDeleted(command.operatorId(),
                        command.operatorAccount(), command.problemId(), command.requestId())),
                draftId -> {
                    DraftProgram deleted = programs.find(draftId, language)
                            .orElseThrow(ProgramNotFoundException::new);
                    if (!programs.delete(draftId, language)) {
                        throw new ProgramNotFoundException();
                    }
                    return new ProgramReceipt(language.name(), deleted.contentDigest(),
                            deleted.byteSize(), deleted.fileName(), command.expectedRevision() + 1);
                });
    }

    private static ProgramReceipt receipt(ValidationLanguage language,
                                          ArtifactStore.StoredArtifact stored, String fileName,
                                          long revision) {
        return new ProgramReceipt(language.name(), stored.contentDigest(), stored.byteSize(),
                fileName, revision);
    }

    private <T> T guarded(ProblemAuditEvent event, long problemId, long operatorId,
                          String operatorAccount, String requestId, Supplier<T> work) {
        try {
            return work.get();
        } catch (RuntimeException rejected) {
            String reason = rejectionReason(rejected);
            if (reason != null) {
                reject(event, problemId, operatorId, operatorAccount, requestId, reason);
            }
            throw rejected;
        }
    }

    private void reject(ProblemAuditEvent event, long problemId, long operatorId,
                        String operatorAccount, String requestId, String reason) {
        try {
            audit.record(ProblemAuditEntry.programChangeRejected(event, operatorId, operatorAccount,
                    reason, problemId, requestId));
        } catch (RuntimeException ignored) {
            // The primary outcome is already determined; leave it untouched.
        }
    }

    /** Maps only the failures this use case can audit; {@code null} means "not a known rejection". */
    private static String rejectionReason(RuntimeException failure) {
        // The order matters: ProgramTooLargeException is an InvalidProgramException subclass and
        // must be classified before its parent, otherwise oversize is audited as the generic reason.
        if (failure instanceof ProgramTooLargeException) {
            return "SIZE";
        }
        if (failure instanceof InvalidProgramException) {
            return "INVALID";
        }
        if (failure instanceof DraftValidationException) {
            return "INVALID";
        }
        // The shared store enforces the same bound while streaming, so a body that lies about its
        // declared size must be classified exactly like a declared oversize.
        if (failure instanceof ArtifactTooLargeException) {
            return "SIZE";
        }
        if (failure instanceof InvalidArtifactException) {
            return "INVALID";
        }
        if (failure instanceof ArtifactStorageException) {
            return "STORAGE";
        }
        if (failure instanceof ProgramSlotOccupiedException) {
            return "SLOT";
        }
        if (failure instanceof ProgramNotFoundException) {
            return "NOT_FOUND";
        }
        if (failure instanceof DraftArtifactSeam.DraftNotFoundException) {
            return "NOT_FOUND";
        }
        if (failure instanceof DraftArtifactSeam.RevisionConflictException) {
            return "REVISION";
        }
        return null;
    }
}
