package com.jack.bytejudge.contest.contest.domain;

import java.util.List;

/** Frozen private judging material for one contest problem version; internal contract only. */
public record ContestMaterial(long versionId, String language, String environmentId,
                              String contentDigest, Integer cpuTimeMs, Integer wallTimeMs,
                              Integer memoryMiB, String validationProgramDigest,
                              long validationProgramByteSize, String validationProgramBase64,
                              List<Point> points) {

    public record Point(String family, int caseOrder, String inputBase64,
                        String expectedOutputBase64, String inputDigest, String expectedOutputDigest) { }
}
