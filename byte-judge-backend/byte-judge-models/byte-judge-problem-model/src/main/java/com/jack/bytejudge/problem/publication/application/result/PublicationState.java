package com.jack.bytejudge.problem.publication.application.result;

import com.jack.bytejudge.problem.admin.domain.model.ProblemStatus;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;

/**
 * What the problem is serving right now, or the version a withdrawal just stopped. {@code version}
 * is null only for a problem that has never been published or is already withdrawn and unknown;
 * {@code repeated} reports that the request was an idempotent replay and created no new version.
 */
public record PublicationState(long problemId, int problemNo, ProblemStatus problemStatus,
                               ProblemVersion version, boolean repeated) {

    public static PublicationState unpublished(long problemId, int problemNo,
                                               ProblemStatus problemStatus) {
        return new PublicationState(problemId, problemNo, problemStatus, null, false);
    }
}
