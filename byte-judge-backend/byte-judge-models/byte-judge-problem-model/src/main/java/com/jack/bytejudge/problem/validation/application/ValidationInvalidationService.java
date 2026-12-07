package com.jack.bytejudge.problem.validation.application;

import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;
import com.jack.bytejudge.problem.validation.application.port.DraftValidationInvalidator;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository;
import com.jack.bytejudge.problem.validation.application.port.ValidationUnitOfWork;

import java.time.Clock;
import java.time.Instant;

/**
 * The single invalidation entry point for all draft writes. The caller's transaction owns the
 * revision advance; this service joins it so invalidation and its audit fact commit together.
 */
public final class ValidationInvalidationService implements DraftValidationInvalidator {
    private final ValidationRoundRepository rounds;
    private final ValidationUnitOfWork unitOfWork;
    private final ProblemAudit audit;
    private final Clock clock;

    public ValidationInvalidationService(ValidationRoundRepository rounds,
                                         ValidationUnitOfWork unitOfWork, ProblemAudit audit) {
        this(rounds, unitOfWork, audit, Clock.systemUTC());
    }

    public ValidationInvalidationService(ValidationRoundRepository rounds,
                                         ValidationUnitOfWork unitOfWork, ProblemAudit audit,
                                         Clock clock) {
        this.rounds = rounds;
        this.unitOfWork = unitOfWork;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    public void invalidateDraft(long problemId, long draftId, long operatorId,
                                String operatorAccount, String requestId, String reason) {
        Instant now = clock.instant();
        // Must join the caller's transaction: a REQUIRES_NEW here could commit an invalidation
        // whose draft write later rolled back. SpringValidationUnitOfWork uses REQUIRED.
        unitOfWork.execute(() -> {
            rounds.invalidateDraft(problemId, draftId, now, operatorId, reason);
            audit.record(ProblemAuditEntry.validationInvalidated(operatorId, operatorAccount, reason,
                    problemId, requestId));
            return null;
        });
    }
}
