package com.jack.bytejudge.problem.program.application.command;

/** Request to remove the draft's program for one language so its slot is free again. */
public record DeleteProgramCommand(long problemId, long expectedRevision, String language,
                                   long operatorId, String operatorAccount, String requestId) {
}
