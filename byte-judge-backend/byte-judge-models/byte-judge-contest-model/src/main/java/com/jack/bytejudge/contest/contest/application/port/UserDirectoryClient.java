package com.jack.bytejudge.contest.contest.application.port;

import java.util.List;
import java.util.Map;

/** Public display names only; no phone, account, password or diagnostic fields. */
public interface UserDirectoryClient {
    Map<Long, String> displayNames(List<Long> userIds);
}
