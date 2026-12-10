package com.jack.bytejudge.problem.publication.infrastructure.persistence.entity;

/** Read-side projection of one frozen validation-program reference ({@code problem_version_program}). */
public record VersionProgramRow(long versionId, long programId, String language,
                                String contentDigest, long byteSize, String fileName) {
}