package com.jack.bytejudge.problem.program.infrastructure.persistence.entity;

/** Read-side program projection; the adapter converts {@code language} back to the domain enum. */
public record ProgramRow(long id, String language, String contentDigest, long byteSize,
                         String fileName) {
}
