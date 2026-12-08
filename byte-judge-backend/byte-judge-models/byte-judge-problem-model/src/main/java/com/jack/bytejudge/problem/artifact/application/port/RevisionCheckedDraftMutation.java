package com.jack.bytejudge.problem.artifact.application.port;

import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;

import java.util.function.Supplier;

/**
 * The shared write protocol for artifact operations that change a live draft.
 *
 * <p>The caller is responsible for request validation and for storing bytes before entering this
 * seam. The seam owns only the part that genuinely repeats: start/join one transaction, lock the
 * draft at the expected revision, apply the operation-specific change, advance the revision with
 * CAS, invalidate validation and record the success audit. Callers still own rejection auditing,
 * which must happen after a failed transaction has unwound.
 */
public interface RevisionCheckedDraftMutation {

    <T> T execute(Command command, Operation<T> operation);

    /**
     * Operation-specific change plus an optional result phase. The default result is the value
     * produced by the change; an operation whose response reads storage after its audit can
     * override {@link #result(Object)} without moving that read outside the transaction.
     */
    @FunctionalInterface
    interface Operation<T> {

        T apply(long draftId);

        default T result(T applied) {
            return applied;
        }
    }

    /**
     * Identity, actor and audit facts for one revision-checked mutation. The success audit is
     * supplied as a factory so the same seam can preserve each operation's exact audit content.
     */
    record Command(long problemId, long expectedRevision, long operatorId, String operatorAccount,
                   String requestId, String invalidationReason,
                   Supplier<ProblemAuditEntry> successAudit) {
    }
}
