package com.jack.bytejudge.submission.submission.interfaces.http.dto;

import com.jack.bytejudge.submission.submission.domain.InvalidSubmissionException;
import tools.jackson.databind.json.JsonMapper;

/** Submission body; no userId or verdict field is accepted. */
public record CreateSubmissionRequest(long problemId, long readVersionId, String language,
                                      String environmentId, String sourceCode, String requestKey,
                                      String scenario) {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static CreateSubmissionRequest parse(byte[] body) {
        try {
            var node = JSON.readTree(body);
            if (node == null || !node.isObject() || node.size() != 7
                    || node.path("problemId").isMissingNode() || node.path("readVersionId").isMissingNode()
                    || node.path("language").isMissingNode() || node.path("environmentId").isMissingNode()
                    || node.path("sourceCode").isMissingNode() || node.path("requestKey").isMissingNode()
                    || node.path("scenario").isMissingNode()) {
                throw new InvalidSubmissionException("Invalid submission body.");
            }
            return new CreateSubmissionRequest(node.path("problemId").asLong(),
                    node.path("readVersionId").asLong(), node.path("language").asString(),
                    node.path("environmentId").asString(), node.path("sourceCode").asString(),
                    node.path("requestKey").asString(), node.path("scenario").asString());
        } catch (InvalidSubmissionException invalid) {
            throw invalid;
        } catch (RuntimeException malformed) {
            throw new InvalidSubmissionException("Invalid submission body.");
        }
    }
}
