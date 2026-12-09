package com.jack.bytejudge.problem.publication.domain;

/**
 * Withdrawal requires something to withdraw: a problem that never reached publication, or was
 * already withdrawn, has no served version. This is a business-rule refusal (400), not a
 * concurrency conflict — the client's copy of the draft is not stale, the action does not apply.
 */
public final class ProblemNotWithdrawableException extends RuntimeException {
    public ProblemNotWithdrawableException() {
        super("The problem is not published, so there is nothing to withdraw.", null, false, false);
    }
}
