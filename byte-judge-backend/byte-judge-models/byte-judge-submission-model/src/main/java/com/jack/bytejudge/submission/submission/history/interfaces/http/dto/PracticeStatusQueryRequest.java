package com.jack.bytejudge.submission.submission.history.interfaces.http.dto;

import com.jack.bytejudge.submission.submission.domain.InvalidSubmissionException;
import tools.jackson.databind.json.JsonMapper;

/** Internal request: only a session userId and decimal-string problem ids. */
public record PracticeStatusQueryRequest(long userId, java.util.List<String> problemIds) {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static PracticeStatusQueryRequest parse(byte[] body) {
        try {
            var node = JSON.readTree(body);
            if (node == null || !node.isObject() || node.size() != 2
                    || !node.path("userId").isNumber() || !node.path("problemIds").isArray()
                    || node.path("problemIds").size() > 50) {
                throw new InvalidSubmissionException("Invalid practice status query.");
            }
            java.util.List<String> ids = new java.util.ArrayList<>();
            for (var id : node.path("problemIds")) {
                if (!id.isString() || !id.asString().matches("\\d{1,19}")) {
                    throw new InvalidSubmissionException("Invalid problem id.");
                }
                ids.add(id.asString());
            }
            return new PracticeStatusQueryRequest(node.path("userId").asLong(), ids);
        } catch (InvalidSubmissionException invalid) {
            throw invalid;
        } catch (RuntimeException malformed) {
            throw new InvalidSubmissionException("Invalid practice status query.");
        }
    }
}
