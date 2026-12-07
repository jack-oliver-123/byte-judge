package com.jack.bytejudge.problem.validation.interfaces.http.dto;

/** Start body; every key is required and language is restricted by the application layer. */
public record StartValidationRequest(String language, String environmentId, Long expectedRevision) {
}
