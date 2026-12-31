package com.jack.bytejudge.submission.submission.infrastructure.client;

import com.jack.bytejudge.submission.submission.application.port.ExecutionMaterial;
import com.jack.bytejudge.submission.submission.application.port.JudgeSubmissionClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Posts to the judge's frozen POST /internal/v1/executions contract. Points are paired from the
 * material's sample/hidden inputs and outputs; the judge re-verifies digests and classifies with
 * BR-03/BR-04. This service never invents expected output or changes the judge contract.
 */
public final class HttpJudgeSubmissionClient implements JudgeSubmissionClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http;
    private final URI endpoint;
    private final String serviceName;
    private final String credential;

    public HttpJudgeSubmissionClient(URI endpoint, String serviceName, String credential,
                                     Duration timeout) {
        if (credential == null || credential.length() < 32 || credential.contains("${")) {
            throw new IllegalStateException("The judge execution credential must be at least 32 characters.");
        }
        this.endpoint = endpoint;
        this.serviceName = serviceName;
        this.credential = credential;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public Verdict execute(long submissionId, long problemId, ExecutionMaterial material,
                           String sourceBase64) {
        String body = JSON.writeValueAsString(
                requestBody(submissionId, problemId, material, sourceBase64));
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(90)).header("Content-Type", "application/json")
                .header("X-Internal-Service", serviceName)
                .header("X-Internal-Credential", credential)
                .header("X-Request-ID", "submission-" + submissionId)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException fault) {
            throw new HttpProblemMaterialClient.ExecutionInfrastructureException(
                    "The judge could not be reached.", fault);
        } catch (InterruptedException fault) {
            Thread.currentThread().interrupt();
            throw new HttpProblemMaterialClient.ExecutionInfrastructureException(
                    "The judge call was interrupted.", fault);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new HttpProblemMaterialClient.ExecutionInfrastructureException(
                    "The judge rejected the execution: HTTP " + response.statusCode());
        }
        try {
            var envelope = JSON.readTree(response.body());
            if (envelope.path("code").asInt(-1) != 0) {
                throw new HttpProblemMaterialClient.ExecutionInfrastructureException(
                        "The judge returned a failed envelope.");
            }
            var data = envelope.path("data");
            String status = data.path("status").asString();
            if (!"PASSED".equals(status) && !"FAILED".equals(status)) {
                throw new HttpProblemMaterialClient.ExecutionInfrastructureException(
                        "The judge returned an unknown execution status.");
            }
            String reason = data.path("executionFailureReason").asString();
            String verdict = "PASSED".equals(status) ? "AC" : verdictOf(reason, data.path("cases"));
            String diagnostics = reason == null || reason.isBlank() ? null : reason;
            return new Verdict(status, verdict, diagnostics);
        } catch (HttpProblemMaterialClient.ExecutionInfrastructureException fault) {
            throw fault;
        } catch (RuntimeException malformed) {
            throw new HttpProblemMaterialClient.ExecutionInfrastructureException(
                    "The judge response could not be read.", malformed);
        }
    }

    private static String verdictOf(String reason, tools.jackson.databind.JsonNode cases) {
        if (reason != null && reason.startsWith("CE")) {
            return "CE";
        }
        if (reason != null && (reason.startsWith("SE") || reason.startsWith("ENVIRONMENT_MISSING"))) {
            return "SE";
        }
        String first = null;
        for (var point : cases) {
            String verdict = point.path("verdict").asString();
            if (first == null) {
                first = verdict;
            } else if (!first.equals(verdict)) {
                return "WA"; // A mixed point result is never AC.
            }
        }
        return first == null ? "SE" : first; // A failed execution with no point result is SE.
    }

    /** Builds the frozen request shape: pointNo counts from 1, paired case numbers are stable. */
    private static Map<String, Object> requestBody(long submissionId, long problemId,
                                                   ExecutionMaterial material, String sourceBase64) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("roundId", Long.toString(submissionId));
        body.put("problemId", Long.toString(problemId));
        body.put("draftRevision", material.versionId());
        body.put("contentDigest", material.contentDigest());
        body.put("language", "JAVA_21");
        body.put("environmentId", material.environmentId());
        body.put("limits", Map.of("cpuTimeMs", material.cpuTimeMs(), "wallTimeMs", material.wallTimeMs(),
                "memoryMiB", material.memoryMiB()));
        body.put("program", Map.of("contentDigest", material.programDigest(),
                "byteSize", material.programByteSize(),
                "sourceBase64", material.programBase64()));
        List<Map<String, Object>> points = new ArrayList<>();
        for (int i = 0; i < material.points().size(); i++) {
            var point = material.points().get(i);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("pointNo", i + 1);
            entry.put("family", point.family());
            entry.put("caseOrder", point.caseOrder());
            // Frozen case numbers are stable and distinct: inputs are odd, outputs are the next
            // even number, so the same case pair always hashes into the same fingerprint.
            entry.put("inputCaseNo", 2 * i + 1);
            entry.put("expectedOutputCaseNo", 2 * i + 2);
            entry.put("inputBase64", point.inputBase64());
            entry.put("expectedOutputBase64", point.expectedOutputBase64());
            points.add(entry);
        }
        body.put("points", points);
        return body;
    }

}
