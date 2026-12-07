package com.jack.bytejudge.problem.validation.interfaces.http.vo;

import com.jack.bytejudge.problem.validation.application.result.ValidationRoundDetail;
import com.jack.bytejudge.problem.validation.domain.model.ValidationRound;

import java.time.Instant;

/** Identifiers are decimal strings so JavaScript clients never lose precision. */
public record ValidationRoundView(String roundId, long problemId, long draftRevision,
                                  String contentDigest, String language, String environmentId,
                                  int roundNo, String status, Instant startedAt, Instant finishedAt,
                                  String resultSummary, String failureReason) {

    public static ValidationRoundView of(ValidationRoundDetail detail) {
        ValidationRound round = detail.round();
        return new ValidationRoundView(Long.toString(round.id()), round.problemId(), round.draftRevision(),
                round.contentDigest(), round.language(), round.environmentId(), round.roundNo(),
                round.status().name(), round.startedAt(), round.finishedAt(), round.resultSummary(),
                round.failureReason());
    }
}
