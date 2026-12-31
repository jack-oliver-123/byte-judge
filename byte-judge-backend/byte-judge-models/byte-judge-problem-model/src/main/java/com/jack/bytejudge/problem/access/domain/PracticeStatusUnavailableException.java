package com.jack.bytejudge.problem.access.domain;

/** Personal status could not be established; failing closed beats reporting UNTRIED. */
public class PracticeStatusUnavailableException extends RuntimeException {
    public PracticeStatusUnavailableException() {
        super("Personal practice status is unavailable.", null, false, false);
    }
}
