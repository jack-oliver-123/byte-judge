package com.jack.bytejudge.problem.validation.interfaces.http.vo;

import com.jack.bytejudge.problem.validation.application.result.ValidationInvalidation;

import java.time.Instant;

public record ValidationInvalidationView(boolean invalidated, Long roundId, String reason,
                                         Instant occurredAt) {

    public static ValidationInvalidationView of(ValidationInvalidation invalidation) {
        return new ValidationInvalidationView(invalidation.invalidated(), invalidation.roundId(),
                invalidation.reason(), invalidation.occurredAt());
    }
}
