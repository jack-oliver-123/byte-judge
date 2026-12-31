package com.jack.bytejudge.submission.submission.history.application.port;

import java.util.List;

/** Public-only frozen statement of one verified historical version; never hidden content. */
public interface HistoricalProblemClient {
    HistoricalProblem read(long problemId, long versionId);

    record HistoricalProblem(long versionId, int versionNo, String title, String difficulty,
                             List<String> tags, String statement, String inputDescription,
                             String outputDescription, Integer timeLimitCpuMs, Integer timeLimitWallMs,
                             Integer memoryLimitMiB, String language, List<Sample> samples) {
    }

    record Sample(String kind, int caseOrder, String content) {
    }
}
