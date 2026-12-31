package com.jack.bytejudge.problem.access.application.port;

import java.util.List;
import java.util.Optional;

/** Read-only, published-only projection of the problem catalogue. Never reads a live draft. */
public interface PublicProblemRepository {

    /** Published, non-deleted problems with a captured snapshot, ordered by problemNo ascending. */
    List<PublishedRow> findPage(List<String> keywords, String difficulty, List<String> tags,
                                long offset, int limit);

    /** Visible rows for authenticated personal-status filtering, ordered by problemNo ascending. */
    List<PublishedRow> findAll(List<String> keywords, String difficulty, List<String> tags);

    long count(List<String> keywords, String difficulty, List<String> tags);

    Optional<PublishedRow> findVisible(long problemId);

    /** The nearest visible problem before/after a problemNo, for library navigation. */
    Long previousProblemId(long problemNo);

    Long nextProblemId(long problemNo);

    record PublishedRow(long problemId, long versionId, int problemNo, int versionNo, String title,
                        String difficulty, List<String> tags) {
    }
}
