package com.jack.bytejudge.problem.publication.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Read-side projection of {@code problem_version_snapshot}; {@code tags} is stored as JSON. */
public record VersionSnapshotRow(long versionId, long problemId, long draftId, long draftRevision,
                                 String title, String statement, String inputDescription,
                                 String outputDescription, String difficulty, String tags,
                                 Integer timeLimitCpuMs, Integer timeLimitWallMs,
                                 Integer memoryLimitMiB, String language, String environmentId,
                                 String contentDigest, LocalDateTime createdAt) {
}