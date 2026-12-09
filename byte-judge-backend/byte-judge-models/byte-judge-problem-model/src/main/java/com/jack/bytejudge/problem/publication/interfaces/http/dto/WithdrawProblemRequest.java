package com.jack.bytejudge.problem.publication.interfaces.http.dto;

/** Withdraw body: the revision the administrator confirmed, exactly like a draft write. */
public record WithdrawProblemRequest(Long expectedRevision) {
}
