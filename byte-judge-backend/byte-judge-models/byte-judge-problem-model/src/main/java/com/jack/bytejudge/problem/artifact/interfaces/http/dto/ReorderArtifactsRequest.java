package com.jack.bytejudge.problem.artifact.interfaces.http.dto;

import java.util.List;

/**
 * Strict JSON body for one display-order change. Every field must be present; identifiers stay as
 * decimal strings, matching the response contract.
 */
public record ReorderArtifactsRequest(Long expectedRevision, List<Item> items) {

    public record Item(String artifactId, Integer displayOrder) {
    }
}
