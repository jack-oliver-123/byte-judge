package com.jack.bytejudge.judge.execution.domain;

/** One reported test-point row: the verdict plus the bounded evidence behind it. */
public record ExecutionCaseVerdict(int caseNo, ExecutionVerdict verdict, String evidenceSummary,
                                   String failureReason) {
}
