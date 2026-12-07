package com.jack.bytejudge.problem.validation.interfaces.http.vo;

import com.jack.bytejudge.problem.validation.application.result.ValidationLatest;

import java.time.Instant;

/** Identifiers are decimal strings so JavaScript clients never lose precision. */
public record ValidationLatestView(long problemId, String status, String roundId, Long draftRevision,
                                   String contentDigest, String language, String environmentId,
                                   Integer roundNo, Instant startedAt, Instant finishedAt,
                                   String resultSummary, String failureReason) {

    public static ValidationLatestView of(ValidationLatest latest) {
        return new ValidationLatestView(latest.problemId(), latest.status(),
                latest.roundId() == null ? null : Long.toString(latest.roundId()),
                latest.draftRevision(), latest.contentDigest(), latest.language(),
                latest.environmentId(), latest.roundNo(), latest.startedAt(), latest.finishedAt(),
                latest.resultSummary(), latest.failureReason());
    }
}
