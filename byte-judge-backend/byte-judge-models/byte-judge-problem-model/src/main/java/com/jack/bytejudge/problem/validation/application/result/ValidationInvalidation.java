package com.jack.bytejudge.problem.validation.application.result;

import java.time.Instant;

public record ValidationInvalidation(boolean invalidated, Long roundId, String reason,
                                     Instant occurredAt) {
}
