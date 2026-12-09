package com.jack.bytejudge.problem.publication.infrastructure.persistence.entity;

/** Read-side projection of one frozen test-point reference ({@code problem_version_artifact}). */
public record VersionArtifactRow(long versionId, long artifactId, String kind, int caseOrder,
                                 int displayOrder, String contentDigest, long byteSize,
                                 String fileName) {
}