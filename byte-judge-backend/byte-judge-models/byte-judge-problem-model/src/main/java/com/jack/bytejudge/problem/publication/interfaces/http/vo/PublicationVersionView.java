package com.jack.bytejudge.problem.publication.interfaces.http.vo;

import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;

import java.time.Instant;
import java.time.format.DateTimeFormatter;

/**
 * One version as the administrator sees it. Identifiers are decimal strings for the same reason
 * problem and round identifiers are: a snowflake long does not survive JavaScript's safe integer
 * range. No draft text, test data or program bytes appear here — the version is identified by what
 * it was proven against, not by copying it.
 */
public record PublicationVersionView(String versionId, int versionNo, long draftRevision,
                                     String contentDigest, String language, String environmentId,
                                     String validationRoundId, String status, String publishedAt,
                                     String withdrawnAt) {

    public static PublicationVersionView of(ProblemVersion version) {
        return new PublicationVersionView(Long.toString(version.id()), version.versionNo(),
                version.draftRevision(), version.contentDigest(), version.language(),
                version.environmentId(), Long.toString(version.validationRoundId()),
                version.status().name(), utc(version.publishedAt()), utc(version.withdrawnAt()));
    }

    private static String utc(Instant value) {
        return value == null ? null : DateTimeFormatter.ISO_INSTANT.format(value);
    }
}
