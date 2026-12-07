package com.jack.bytejudge.problem.validation.interfaces.http.vo;

import com.jack.bytejudge.problem.validation.application.result.ValidationInvalidation;

import java.time.Instant;

/** Identifiers are decimal strings so JavaScript clients never lose precision. */
public record ValidationInvalidationView(boolean invalidated, String roundId, String reason,
                                         Instant occurredAt) {

    public static ValidationInvalidationView of(ValidationInvalidation invalidation) {
        return new ValidationInvalidationView(invalidation.invalidated(),
                invalidation.roundId() == null ? null : Long.toString(invalidation.roundId()),
                invalidation.reason(), invalidation.occurredAt());
    }
}
