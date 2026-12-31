package com.jack.bytejudge.submission.submission.application;

import com.jack.bytejudge.submission.submission.domain.InvalidSubmissionException;

import java.time.Instant;
import java.time.format.DateTimeParseException;

/** FR-09: validated ownership-scoped history filters. V1 stores AFTER_CONTEST internally. */
public record HistoryFilters(Long problemId, String verdict, String language, String status,
                             String scenario, Long contestId, Instant from, Instant to) {

    private static final java.util.Set<String> VERDICTS = java.util.Set.of(
            "AC", "WA", "CE", "TLE", "MLE", "RE", "OLE", "SE");
    private static final java.util.Set<String> STATUSES = java.util.Set.of("WAITING", "RUNNING", "FINISHED");
    private static final java.util.Set<String> SCENARIOS = java.util.Set.of("PRACTICE", "CONTEST", "POST_CONTEST");

    public static HistoryFilters parse(Long problemId, String verdict, String language, String status,
                                       String scenario, Long contestId, String from, String to) {
        requirePositive(problemId, "problemId");
        requirePositive(contestId, "contestId");
        if (verdict != null && !verdict.isBlank() && !VERDICTS.contains(verdict)) {
            throw invalid();
        }
        if (language != null && !language.isBlank() && !"JAVA_21".equals(language)) {
            throw invalid();
        }
        if (status != null && !status.isBlank() && !STATUSES.contains(status)) {
            throw invalid();
        }
        String storedScenario = null;
        if (scenario != null && !scenario.isBlank()) {
            if (!SCENARIOS.contains(scenario)) {
                throw invalid();
            }
            storedScenario = "POST_CONTEST".equals(scenario) ? "AFTER_CONTEST" : scenario;
        }
        Instant fromInstant = parseInstant(from);
        Instant toInstant = parseInstant(to);
        if (fromInstant != null && toInstant != null && !fromInstant.isBefore(toInstant)) {
            throw invalid();
        }
        return new HistoryFilters(problemId, blankToNull(verdict), blankToNull(language),
                blankToNull(status), storedScenario, contestId == null || contestId <= 0 ? null : contestId,
                fromInstant, toInstant);
    }

    private static void requirePositive(Long value, String name) {
        if (value != null && value <= 0) {
            throw new InvalidSubmissionException("Invalid " + name + ".");
        }
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            Instant instant = Instant.parse(value);
            if (!value.endsWith("Z")) {
                throw invalid();
            }
            return instant;
        } catch (DateTimeParseException bad) {
            throw invalid();
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static InvalidSubmissionException invalid() {
        return new InvalidSubmissionException("Invalid history filter.");
    }
}
