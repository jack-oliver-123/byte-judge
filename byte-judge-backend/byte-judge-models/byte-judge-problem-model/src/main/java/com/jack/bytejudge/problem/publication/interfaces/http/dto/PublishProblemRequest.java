package com.jack.bytejudge.problem.publication.interfaces.http.dto;

/**
 * Publish body. {@code expectedRevision} is the revision the administrator confirmed, and {@code
 * language}/{@code environmentId} name the environment the validation must have run in; the gate
 * compares all three, so omitting an environment cannot widen what may be published.
 */
public record PublishProblemRequest(Long expectedRevision, String language, String environmentId) {
}
