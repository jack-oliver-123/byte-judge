package com.jack.bytejudge.submission.contest.application.port;

import java.util.List;

/** Reads one frozen private contest problem version's hidden material from the contest service. */
public interface ContestMaterialClient {
    ContestMaterial fetch(long contestId, int position, long versionId);

    record ContestMaterial(long versionId, String language, String environmentId,
                           String contentDigest, Integer cpuTimeMs, Integer wallTimeMs,
                           Integer memoryMiB, String validationProgramDigest,
                           long validationProgramByteSize, String validationProgramBase64,
                           List<Point> points) { }

    record Point(String family, int caseOrder, String inputBase64,
                 String expectedOutputBase64, String inputDigest, String expectedOutputDigest) { }
}
