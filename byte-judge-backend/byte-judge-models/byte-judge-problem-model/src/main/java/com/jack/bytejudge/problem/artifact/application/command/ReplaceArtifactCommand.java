package com.jack.bytejudge.problem.artifact.application.command;

import java.io.InputStream;

/**
 * Replacement of one slot's file. The slot identity (kind, caseOrder) and the display order are
 * fixed by the existing manifest; only the content identity and display name change. Bytes are
 * consumed synchronously, exactly like an upload.
 */
public record ReplaceArtifactCommand(long problemId, long artifactId, long expectedRevision,
                                     long declaredSize, String fileName, InputStream content,
                                     long operatorId, String operatorAccount, String requestId) {
}
