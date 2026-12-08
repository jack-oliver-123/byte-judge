package com.jack.bytejudge.problem.artifact.application;

import com.jack.bytejudge.problem.artifact.application.port.ArtifactUnitOfWork;
import com.jack.bytejudge.problem.artifact.application.port.DraftArtifactSeam;
import com.jack.bytejudge.problem.artifact.application.port.RevisionCheckedDraftMutation;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.validation.application.port.DraftValidationInvalidator;

/**
 * Deep implementation of the artifact write protocol. It keeps the draft lock, the caller's
 * operation-specific manifest change, the CAS revision advance, validation invalidation and the
 * success audit in one database transaction, in the same order the artifact endpoints already used.
 */
public final class DefaultRevisionCheckedDraftMutation implements RevisionCheckedDraftMutation {

    private final DraftArtifactSeam drafts;
    private final ArtifactUnitOfWork unitOfWork;
    private final DraftValidationInvalidator invalidator;
    private final ProblemAudit audit;

    public DefaultRevisionCheckedDraftMutation(DraftArtifactSeam drafts, ArtifactUnitOfWork unitOfWork,
                                               DraftValidationInvalidator invalidator,
                                               ProblemAudit audit) {
        this.drafts = drafts;
        this.unitOfWork = unitOfWork;
        this.invalidator = invalidator;
        this.audit = audit;
    }

    @Override
    public <T> T execute(Command command, Operation<T> operation) {
        return unitOfWork.execute(() -> {
            long draftId = drafts.lockForArtifact(command.problemId(), command.expectedRevision());
            T applied = operation.apply(draftId);
            if (!drafts.advanceRevision(draftId, command.expectedRevision())) {
                throw new DraftArtifactSeam.RevisionConflictException();
            }
            invalidator.invalidateDraft(command.problemId(), draftId, command.operatorId(),
                    command.operatorAccount(), command.requestId(), command.invalidationReason());
            audit.record(command.successAudit().get());
            return operation.result(applied);
        });
    }
}
