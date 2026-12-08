package com.jack.bytejudge.problem.program.infrastructure.persistence.entity;

/**
 * Flat row passed to the program insert statement; {@code language} is the stored enum name and
 * {@code operatorId} fills both the creator and the updater, because a registration is also the
 * first update of its own row.
 */
public record ProgramInsertRow(long id, long draftId, String language, String contentDigest,
                               long byteSize, String fileName, long operatorId) {
}
