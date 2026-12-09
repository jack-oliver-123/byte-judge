package com.jack.bytejudge.problem.publication.application.command;

import com.jack.bytejudge.problem.admin.application.AdminActor;

/**
 * Publish request. {@code expectedRevision} is what the administrator had on screen, {@code
 * language} and {@code environmentId} are the pair the validation must have run under: the gate
 * compares all three against the stored proof, so a client cannot publish content that passed in a
 * different environment by leaving the field out.
 */
public record PublishProblemCommand(long problemId, long expectedRevision, String language,
                                    String environmentId, AdminActor actor, String requestId) {
}
