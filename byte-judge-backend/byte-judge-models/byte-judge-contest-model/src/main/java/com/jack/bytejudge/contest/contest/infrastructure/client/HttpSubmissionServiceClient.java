package com.jack.bytejudge.contest.contest.infrastructure.client;

import com.jack.bytejudge.common.web.InternalCallGuard;
import com.jack.bytejudge.contest.contest.application.port.SubmissionServiceClient;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException.Reason;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Trusted internal calls to the submission service's contest admission and authority snapshot. */
public final class HttpSubmissionServiceClient implements SubmissionServiceClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String CALLER = "contest";

    private final ServiceUriResolver resolver;
    private final String credential;
    private final HttpClient http;
    private final Duration timeout;

    public HttpSubmissionServiceClient(ServiceUriResolver resolver, String credential, Duration timeout) {
        this.resolver = resolver;
        this.credential = credential;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public AcceptResult acceptContestSubmission(ContestSubmissionCommand command) {
        JsonNode data = post("/internal/v1/contest-submissions", Map.ofEntries(
                Map.entry("contestId", Long.toString(command.contestId())),
                Map.entry("userId", Long.toString(command.userId())),
                Map.entry("problemId", Long.toString(command.problemId())),
                Map.entry("versionId", Long.toString(command.versionId())),
                Map.entry("position", Integer.toString(command.position())),
                Map.entry("language", command.language()),
                Map.entry("environmentId", command.environmentId()),
                Map.entry("sourceCode", command.sourceCode() == null ? "" : command.sourceCode()),
                Map.entry("requestKey", command.requestKey() == null ? "" : command.requestKey()),
                Map.entry("scenario", command.scenario()),
                Map.entry("startAt", command.startAt().toString()),
                Map.entry("endAt", command.endAt().toString())));
        return new AcceptResult(Long.parseLong(data.path("submissionId").asString()),
                Instant.parse(data.path("acceptedAt").asString()),
                Long.parseLong(data.path("verifiedVersionId").asString()));
    }

    @Override
    public long acceptContestRun(long userId, long contestId, long problemId, String sourceCode,
                                 String customInput, String requestKey, String environmentId) {
        JsonNode data = post("/internal/v1/contest-runs", Map.of(
                "userId", Long.toString(userId),
                "contestId", Long.toString(contestId),
                "problemId", Long.toString(problemId),
                "sourceCode", sourceCode == null ? "" : sourceCode,
                "customInput", customInput == null ? "" : customInput,
                "requestKey", requestKey == null ? "" : requestKey,
                "environmentId", environmentId == null ? "" : environmentId));
        return Long.parseLong(data.path("runId").asString());
    }

    @Override
    public AuthoritativeSnapshot snapshot(long contestId) {
        JsonNode data = get("/internal/v1/contests/" + contestId + "/submissions");
        List<OfficialRow> rows = new ArrayList<>();
        for (JsonNode node : data.path("submissions")) {
            rows.add(new OfficialRow(Long.parseLong(node.path("submissionId").asString()),
                    Long.parseLong(node.path("userId").asString()),
                    Long.parseLong(node.path("problemId").asString()),
                    Long.parseLong(node.path("versionId").asString()),
                    Instant.parse(node.path("acceptedAt").asString()),
                    node.path("scenario").asString(),
                    node.path("status").asString(),
                    node.path("effectiveVerdict").isNull() ? null : node.path("effectiveVerdict").asString(),
                    node.path("resultRevision").asLong()));
        }
        return new AuthoritativeSnapshot(contestId, Instant.parse(data.path("serverTime").asString()),
                data.path("admissionRevision").asLong(), data.path("resultRevision").asLong(),
                data.path("activeCount").asInt(), List.copyOf(rows));
    }

    @Override
    public boolean rejudge(long contestId, long submissionId, String verdict) {
        try {
            JsonNode response = send(HttpRequest.newBuilder(
                            resolver.resolve("/internal/v1/contests/" + contestId
                                    + "/submissions/" + submissionId + "/rejudge"))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header(InternalCallGuard.CALLER_HEADER, CALLER)
                    .header(InternalCallGuard.CREDENTIAL_HEADER, credential)
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of(
                            "verdict", verdict))))
                    .build());
            return response != null && response.path("code").asInt() == 0;
        } catch (RuntimeException failure) {
            return false;
        }
    }

    private JsonNode post(String path, Map<String, String> body) {
        try {
            return send(HttpRequest.newBuilder(resolver.resolve(path))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header(InternalCallGuard.CALLER_HEADER, CALLER)
                    .header(InternalCallGuard.CREDENTIAL_HEADER, credential)
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
                    .build());
        } catch (ContestRejectedException rejected) {
            throw rejected;
        } catch (RuntimeException failure) {
            throw new ContestRejectedException(Reason.RESULT_UNAVAILABLE, "提交服务不可用，请稍后重试。");
        }
    }

    private JsonNode get(String path) {
        try {
            return send(HttpRequest.newBuilder(resolver.resolve(path))
                    .timeout(timeout)
                    .header(InternalCallGuard.CALLER_HEADER, CALLER)
                    .header(InternalCallGuard.CREDENTIAL_HEADER, credential)
                    .GET()
                    .build());
        } catch (ContestRejectedException rejected) {
            throw rejected;
        } catch (RuntimeException failure) {
            throw new ContestRejectedException(Reason.RESULT_UNAVAILABLE, "提交服务不可用，请稍后重试。");
        }
    }

    private JsonNode send(HttpRequest request) {
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode envelope = JSON.readTree(response.body());
            if (response.statusCode() < 200 || response.statusCode() >= 300
                    || envelope == null || envelope.path("code").asInt() != 0) {
                String reason = envelope == null ? "" : envelope.path("data").path("reason").asString();
                if (!reason.isBlank()) {
                    throw new ContestRejectedException(mapReason(reason), "提交受理被拒绝：" + reason);
                }
                throw new ContestRejectedException(Reason.RESULT_UNAVAILABLE, "提交服务返回异常。");
            }
            return envelope.path("data");
        } catch (java.io.IOException | InterruptedException failure) {
            throw new ContestRejectedException(Reason.RESULT_UNAVAILABLE, "提交服务暂不可用。");
        }
    }

    private static Reason mapReason(String reason) {
        return switch (reason) {
            case "REGISTRATION_CLOSED", "NOT_REGISTERED", "WITHDRAWN",
                 "VERSION_CONFLICT", "INVALID_SUBMISSION" -> Reason.valueOf(reason);
            default -> Reason.RESULT_UNAVAILABLE;
        };
    }
}
