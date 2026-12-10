package com.jack.bytejudge.problem.publication.interfaces.http.vo;

/**
 * Conflict echo for a refused publish or withdrawal. It reuses the frozen {@code 40910} code and
 * adds the failing clause, so the client can distinguish "reload the draft" from "re-validate" and
 * "withdraw first" without parsing a message.
 */
public record PublicationConflictView(String reason, long currentRevision,
                                      String currentContentDigest) {
}
