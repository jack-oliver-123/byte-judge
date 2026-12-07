package com.jack.bytejudge.problem.validation.interfaces.http.vo;

import com.jack.bytejudge.problem.validation.application.result.ValidationInvalidation;
import com.jack.bytejudge.problem.validation.application.result.ValidationLatest;
import com.jack.bytejudge.problem.validation.application.result.ValidationRoundDetail;
import com.jack.bytejudge.problem.validation.domain.model.ValidationRound;
import com.jack.bytejudge.problem.validation.domain.model.ValidationStatus;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** roundId is a Snowflake long: it must travel as a JSON string to survive JavaScript parsing. */
class ValidationViewJsonTest {
    private static final long LARGE_ID = 2_129_849_093_143_400_450L;
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void latestSerializesRoundIdAsDecimalString() {
        var latest = new ValidationLatest(11L, "FAILED", LARGE_ID, 3L, "a".repeat(64), "JAVA_21",
                "java-21-local", 1, Instant.parse("2026-12-07T10:00:00Z"), null, null,
                "EXECUTOR_UNAVAILABLE");
        String body = json.writeValueAsString(ValidationLatestView.of(latest));

        assertThat(json.readTree(body).get("roundId").isString()).isTrue();
        assertThat(json.readTree(body).get("roundId").asString()).isEqualTo("2129849093143400450");
    }

    @Test
    void roundAndInvalidationSerializeRoundIdAsDecimalString() {
        var round = new ValidationRound(LARGE_ID, 11L, 22L, 3L, "a".repeat(64), "JAVA_21",
                "java-21-local", 1, ValidationStatus.FAILED,
                Instant.parse("2026-12-07T10:00:00Z"), Instant.parse("2026-12-07T10:00:01Z"),
                "EXECUTION_FAILED", "EXECUTOR_UNAVAILABLE", 9L,
                Instant.parse("2026-12-07T10:00:00Z"), 9L, Instant.parse("2026-12-07T10:00:01Z"));
        String roundBody = json.writeValueAsString(
                ValidationRoundView.of(new ValidationRoundDetail(round)));
        assertThat(json.readTree(roundBody).get("roundId").isString()).isTrue();
        assertThat(json.readTree(roundBody).get("roundId").asString())
                .isEqualTo("2129849093143400450");

        var invalidation = new ValidationInvalidation(true, LARGE_ID, "DRAFT_SAVE",
                Instant.parse("2026-12-07T10:00:01Z"));
        String invalidationBody = json.writeValueAsString(
                ValidationInvalidationView.of(invalidation));
        assertThat(json.readTree(invalidationBody).get("roundId").isString()).isTrue();
        assertThat(json.readTree(invalidationBody).get("roundId").asString())
                .isEqualTo("2129849093143400450");
    }
}
