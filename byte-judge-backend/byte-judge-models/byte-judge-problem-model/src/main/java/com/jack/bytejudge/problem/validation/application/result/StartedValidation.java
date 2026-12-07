package com.jack.bytejudge.problem.validation.application.result;

import com.jack.bytejudge.problem.validation.domain.model.ValidationStatus;

public record StartedValidation(long roundId, long draftRevision, String contentDigest,
                                String language, String environmentId, ValidationStatus status) {
}
