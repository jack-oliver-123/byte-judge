package com.jack.bytejudge.problem.artifact.domain;

/**
 * The referenced manifest does not exist in the addressed draft, either because the identifier is
 * unknown, belongs to another draft, or its slot was already deleted. Reported as NOT_FOUND; the
 * message never distinguishes those cases, so an identifier from another draft is not confirmed.
 */
public final class ArtifactNotFoundException extends RuntimeException {
    public ArtifactNotFoundException() {
        super("The test-data manifest was not found.", null, false, false);
    }
}
