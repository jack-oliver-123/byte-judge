package com.jack.bytejudge.problem.program.application.command;

import java.io.InputStream;

/** Request to register the draft's first program for one language. */
public record RegisterProgramCommand(long problemId, long expectedRevision, String language,
                                     long declaredSize, String fileName, InputStream content,
                                     long operatorId, String operatorAccount, String requestId) {
}
