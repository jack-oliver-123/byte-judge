package com.jack.bytejudge.submission.run.interfaces.http.dto;

import com.jack.bytejudge.submission.submission.domain.InvalidSubmissionException;
import tools.jackson.databind.json.JsonMapper;

/** RUN body: custom input only, never expected output or hidden data. */
public record CreateRunRequest(long problemId, String sourceCode, String customInput, String requestKey) {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static CreateRunRequest parse(byte[] body) {
        try {
            var node = JSON.readTree(body);
            if (node == null || !node.isObject() || node.size() != 4
                    || node.path("problemId").isMissingNode() || node.path("sourceCode").isMissingNode()
                    || node.path("customInput").isMissingNode() || node.path("requestKey").isMissingNode()) {
                throw new InvalidSubmissionException("Invalid run body.");
            }
            return new CreateRunRequest(node.path("problemId").asLong(), node.path("sourceCode").asString(),
                    node.path("customInput").asString(), node.path("requestKey").asString());
        } catch (InvalidSubmissionException invalid) {
            throw invalid;
        } catch (RuntimeException malformed) {
            throw new InvalidSubmissionException("Invalid run body.");
        }
    }
}
