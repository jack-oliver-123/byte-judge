package com.jack.bytejudge.submission.submission.application.port;

import java.util.List;

/** Frozen material for one served problem version; includes hidden points and the program. */
public record ExecutionMaterial(long versionId, String contentDigest, String language,
                                String environmentId, int cpuTimeMs, int wallTimeMs, int memoryMiB,
                                String programDigest, long programByteSize, String programBase64,
                                List<Point> points) {
    public record Point(String family, int caseOrder, String inputBase64, String expectedOutputBase64) { }
}
