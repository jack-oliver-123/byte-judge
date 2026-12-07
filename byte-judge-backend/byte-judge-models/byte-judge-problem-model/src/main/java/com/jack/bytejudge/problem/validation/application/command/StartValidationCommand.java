package com.jack.bytejudge.problem.validation.application.command;

import com.jack.bytejudge.problem.admin.application.AdminActor;

/** Request to freeze the current draft and create one RUNNING validation round. */
public record StartValidationCommand(long problemId, long expectedRevision, String language,
                                     String environmentId, AdminActor actor, String requestId) {
}
