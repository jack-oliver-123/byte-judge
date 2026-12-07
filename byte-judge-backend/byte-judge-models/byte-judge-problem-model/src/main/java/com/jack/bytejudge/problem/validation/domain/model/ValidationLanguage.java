package com.jack.bytejudge.problem.validation.domain.model;

import com.jack.bytejudge.problem.admin.domain.DraftValidationException;

/** Java 21 is the only supported validation language in V1. */
public enum ValidationLanguage {
    JAVA_21;

    public static ValidationLanguage parse(String raw) {
        if (!"JAVA_21".equals(raw)) {
            throw new DraftValidationException("Only JAVA_21 validation is supported.");
        }
        return JAVA_21;
    }
}
