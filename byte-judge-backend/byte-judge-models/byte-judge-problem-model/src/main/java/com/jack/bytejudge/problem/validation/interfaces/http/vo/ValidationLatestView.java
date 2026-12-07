package com.jack.bytejudge.problem.validation.interfaces.http.vo;

import com.jack.bytejudge.problem.validation.application.result.ValidationLatest;

import java.time.Instant;

public record ValidationLatestView(long problemId, String status, Long roundId, Long draftRevision,
                                   String contentDigest, String language, String environmentId,
                                   Integer roundNo, Instant startedAt, Instant finishedAt,
                                   String resultSummary, String failureReason) {

    public static ValidationLatestView of(ValidationLatest latest) {
        return new ValidationLatestView(latest.problemId(), latest.status(), latest.roundId(),
                latest.draftRevision(), latest.contentDigest(), latest.language(),
                latest.environmentId(), latest.roundNo(), latest.startedAt(), latest.finishedAt(),
                latest.resultSummary(), latest.failureReason());
    }
}
