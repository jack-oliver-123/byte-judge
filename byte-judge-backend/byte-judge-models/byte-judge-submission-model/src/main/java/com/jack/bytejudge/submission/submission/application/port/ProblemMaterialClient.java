package com.jack.bytejudge.submission.submission.application.port;

/** Fetches a served version's frozen judging material from the problem service. */
public interface ProblemMaterialClient {
    ExecutionMaterial fetch(long problemId);
}
