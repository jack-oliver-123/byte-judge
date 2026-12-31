package com.jack.bytejudge.problem.access.application.port;

import java.util.List;
import java.util.Set;

/** Internal source of personal practice status; null/empty means dependency unavailable. */
public interface PracticeStatusProvider {
    String status(long userId, long problemId);

    Set<Long> matchingIds(long userId, String status, List<Long> visibleProblemIds);
}
