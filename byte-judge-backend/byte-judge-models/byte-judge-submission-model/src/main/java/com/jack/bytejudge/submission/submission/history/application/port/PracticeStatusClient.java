package com.jack.bytejudge.submission.submission.history.application.port;

/** Read-only practice status facts needed by the problem service, authenticated internally. */
public interface PracticeStatusClient {
    /** Returns PASSED/ATTEMPTED/UNTRIED, or null when the submission service cannot be trusted. */
    String status(long userId, long problemId);

    /** Returns the visible problem IDs matching the status, or null on dependency failure. */
    java.util.Set<Long> matchingIds(long userId, String status, java.util.List<Long> visibleProblemIds);
}
