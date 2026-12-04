package com.jack.bytejudge.problem.artifact.application.command;

import java.util.List;

/**
 * One atomic display-order change. The list may cover a subset of the draft's manifests; the
 * manifests it names are reordered together and everything else keeps its current order. Raw
 * identifiers stay as strings because the protocol serialises identifiers that way.
 */
public record ReorderArtifactsCommand(long problemId, long expectedRevision, List<Item> items,
                                      long operatorId, String operatorAccount, String requestId) {

    public record Item(String artifactId, Integer displayOrder) {
    }
}
