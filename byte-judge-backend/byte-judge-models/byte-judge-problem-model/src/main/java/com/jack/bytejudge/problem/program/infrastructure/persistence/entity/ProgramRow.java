package com.jack.bytejudge.problem.program.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Read-side program projection; the adapter converts {@code language} back to the domain enum. */
public record ProgramRow(long id, String language, String contentDigest, long byteSize,
                         String fileName, LocalDateTime updatedAt) {
}
