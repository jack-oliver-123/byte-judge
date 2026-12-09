package com.jack.bytejudge.problem.admin.domain.model;

/**
 * Stable problem state stored in {@code problem.status}. {@code PUBLISHED} means a version is being
 * served and the problem must be withdrawn before it can be edited or deleted; withdrawal returns
 * the row to {@code DRAFT}.
 */
public enum ProblemStatus {
    DRAFT,
    PUBLISHED,
    DELETED;

    public static ProblemStatus fromColumn(String value) {
        return value == null ? null : valueOf(value);
    }
}
