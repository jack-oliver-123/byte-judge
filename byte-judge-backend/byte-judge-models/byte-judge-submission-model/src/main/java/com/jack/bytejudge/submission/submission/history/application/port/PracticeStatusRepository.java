package com.jack.bytejudge.submission.submission.history.application.port;

import java.util.Set;

/** User-scoped practice facts derived from accepted formal submissions only. */
public interface PracticeStatusRepository {
    Set<String> verdictsFor(long userId, long problemId);

    Set<Long> problemIdsWithAny(long userId);

    Set<Long> problemIdsWithAc(long userId);
}
