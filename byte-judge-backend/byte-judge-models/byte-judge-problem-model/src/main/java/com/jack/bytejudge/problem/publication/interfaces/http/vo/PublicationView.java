package com.jack.bytejudge.problem.publication.interfaces.http.vo;

import com.jack.bytejudge.problem.publication.application.result.PublicationState;

/**
 * Publication state of one problem: what it is serving (or null when nothing is served) and, for a
 * write, whether the request was an idempotent replay. {@code problemStatus} is the stored problem
 * state, so a client can tell {@code PUBLISHED} from {@code DRAFT} without inferring it from
 * {@code version}.
 */
public record PublicationView(String id, int problemNo, String problemStatus,
                              PublicationVersionView version, boolean repeated) {

    public static PublicationView of(PublicationState state) {
        return new PublicationView(Long.toString(state.problemId()), state.problemNo(),
                state.problemStatus().name(),
                state.version() == null ? null : PublicationVersionView.of(state.version()),
                state.repeated());
    }
}
