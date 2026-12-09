package com.jack.bytejudge.problem.publication.application.command;

import com.jack.bytejudge.problem.admin.application.AdminActor;

/** Withdraw request: the served version is stopped, its row and history are kept. */
public record WithdrawProblemCommand(long problemId, long expectedRevision, AdminActor actor,
                                     String requestId) {
}
