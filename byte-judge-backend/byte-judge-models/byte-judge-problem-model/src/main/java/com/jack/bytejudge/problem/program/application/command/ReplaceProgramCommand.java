package com.jack.bytejudge.problem.program.application.command;

import java.io.InputStream;

/** Request to replace the content of an already registered program, keeping its slot. */
public record ReplaceProgramCommand(long problemId, long expectedRevision, String language,
                                    long declaredSize, String fileName, InputStream content,
                                    long operatorId, String operatorAccount, String requestId) {
}
