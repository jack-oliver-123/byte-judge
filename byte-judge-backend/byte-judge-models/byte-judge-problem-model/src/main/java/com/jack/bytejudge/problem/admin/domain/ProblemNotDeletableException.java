package com.jack.bytejudge.problem.admin.domain;

/**
 * A problem that is currently being served cannot be deleted: FR-11 requires withdrawal first, and
 * only the withdrawn problem (back in {@code DRAFT}) may be logically deleted. The version history
 * itself is never deleted, so the refusal protects the served version rather than the record.
 */
public final class ProblemNotDeletableException extends RuntimeException {
    public ProblemNotDeletableException() {
        super("Withdraw the published problem before deleting it.", null, false, false);
    }
}
