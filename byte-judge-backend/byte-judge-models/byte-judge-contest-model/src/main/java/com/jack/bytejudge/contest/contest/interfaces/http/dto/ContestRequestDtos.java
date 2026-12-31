package com.jack.bytejudge.contest.contest.interfaces.http.dto;

import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException.Reason;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Strict protocol bodies; long ids arrive as decimal strings and no extra field is accepted. */
public final class ContestRequestDtos {
    private static final JsonMapper STRICT = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    private ContestRequestDtos() { }

    public static <T> T read(byte[] body, Class<T> type) {
        try {
            T value = STRICT.readValue(body, type);
            if (value == null) {
                throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "请求体为空。");
            }
            return value;
        } catch (JacksonException malformed) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "请求体格式不合法。");
        }
    }

    public static long positive(String value, String name) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, name + " 必须为正整数。");
        }
        return Long.parseLong(value);
    }

    public static int positiveInt(Integer value, String name) {
        if (value == null || value < 1 || value > 20) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, name + " 必须在 1～20 之间。");
        }
        return value;
    }

    public record ContestRunRequest(Integer position, String sourceCode, String customInput,
                                    String requestKey) { }

    public record ContestSubmissionRequest(Integer position, String problemId, String versionId,
                                           String language, String environmentId, String sourceCode,
                                           String requestKey, String scenario) { }

    public record FixtureProblemRequest(Integer position, String problemId, String versionId,
                                        int problemNo, int versionNo, String title, String difficulty,
                                        java.util.List<String> tags, String statement,
                                        String inputDescription, String outputDescription,
                                        Integer timeLimitCpuMs, Integer timeLimitWallMs,
                                        Integer memoryLimitMiB, String language, String environmentId,
                                        java.util.List<com.jack.bytejudge.contest.contest.application.ContestViews.SampleView> samples,
                                        com.jack.bytejudge.contest.contest.domain.ContestMaterial material) { }

    public record FixturePublishRequest(String name, String description, String startAt, String endAt,
                                        java.util.List<FixtureProblemRequest> problems) { }

    public record FixtureRescheduleRequest(String startAt, String endAt) { }

    public record FixtureRejudgeRequest(String submissionId, String verdict) { }
}
