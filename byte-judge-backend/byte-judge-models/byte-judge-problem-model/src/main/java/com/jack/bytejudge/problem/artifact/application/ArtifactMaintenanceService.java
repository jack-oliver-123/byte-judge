package com.jack.bytejudge.problem.artifact.application;

import com.jack.bytejudge.problem.artifact.application.command.DeleteArtifactCommand;
import com.jack.bytejudge.problem.artifact.application.command.ReorderArtifactsCommand;
import com.jack.bytejudge.problem.artifact.application.command.ReplaceArtifactCommand;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.application.port.DraftArtifactSeam;
import com.jack.bytejudge.problem.artifact.application.port.RevisionCheckedDraftMutation;
import com.jack.bytejudge.problem.artifact.application.result.ArtifactChange;
import com.jack.bytejudge.problem.artifact.application.result.ArtifactDeletion;
import com.jack.bytejudge.problem.artifact.application.result.ArtifactReorder;
import com.jack.bytejudge.problem.artifact.domain.ArtifactNotFoundException;
import com.jack.bytejudge.problem.artifact.domain.ArtifactRules;
import com.jack.bytejudge.problem.artifact.domain.ArtifactStorageException;
import com.jack.bytejudge.problem.artifact.domain.ArtifactTooLargeException;
import com.jack.bytejudge.problem.artifact.domain.InvalidArtifactException;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.artifact.domain.repository.ArtifactManifestRepository;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEvent;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Test-data maintenance: replacing a slot's file, deleting a slot and reordering the display.
 *
 * <p>All three use cases follow the registration ordering contract: storage (only for a
 * replacement) happens before the transaction, then inside one transaction the draft row is
 * locked, the manifest change is applied, the revision is advanced and the success audit is
 * written. A rejection is audited after the failing transaction has unwound. Deleting a manifest
 * never removes the digest object from the volume, because other manifests may still reference it.
 */
public final class ArtifactMaintenanceService {
    private final ArtifactStore store;
    private final ArtifactManifestRepository manifests;
    private final RevisionCheckedDraftMutation mutations;
    private final ProblemAudit audit;

    public ArtifactMaintenanceService(ArtifactStore store, ArtifactManifestRepository manifests,
                                      RevisionCheckedDraftMutation mutations, ProblemAudit audit) {
        this.store = store;
        this.manifests = manifests;
        this.mutations = mutations;
        this.audit = audit;
    }

    public ArtifactChange replace(ReplaceArtifactCommand command) {
        return guarded(ProblemAuditEvent.ARTIFACT_REPLACE, command.problemId(),
                command.operatorId(), command.operatorAccount(), command.requestId(),
                () -> replaceOrThrow(command));
    }

    public ArtifactDeletion delete(DeleteArtifactCommand command) {
        return guarded(ProblemAuditEvent.ARTIFACT_DELETE, command.problemId(),
                command.operatorId(), command.operatorAccount(), command.requestId(),
                () -> deleteOrThrow(command));
    }

    public ArtifactReorder reorder(ReorderArtifactsCommand command) {
        return guarded(ProblemAuditEvent.ARTIFACT_ORDER, command.problemId(),
                command.operatorId(), command.operatorAccount(), command.requestId(),
                () -> reorderOrThrow(command));
    }

    private ArtifactChange replaceOrThrow(ReplaceArtifactCommand command) {
        ArtifactRules.validateExpectedRevision(command.expectedRevision());
        ArtifactRules.validateDeclaredSize(command.declaredSize());
        String fileName = ArtifactRules.safeFileName(command.fileName());

        ArtifactStore.StoredArtifact stored = store.store(command.content());

        return mutations.execute(draftWrite(command.problemId(), command.expectedRevision(),
                command.operatorId(), command.operatorAccount(), command.requestId(),
                "ARTIFACT_REPLACE", () -> ProblemAuditEntry.artifactReplaced(command.operatorId(),
                        command.operatorAccount(), command.problemId(), command.requestId())),
                draftId -> {
                    ArtifactManifest current = requireLive(draftId, command.artifactId());
                    if (!manifests.updateContent(draftId, current.id(), stored.contentDigest(),
                            stored.byteSize(), fileName)) {
                        throw new ArtifactNotFoundException();
                    }
                    return new ArtifactChange(current.id(), stored.contentDigest(), stored.byteSize(),
                            fileName, current.kind(), current.caseOrder(), current.displayOrder(),
                            command.expectedRevision() + 1);
                });
    }

    private ArtifactDeletion deleteOrThrow(DeleteArtifactCommand command) {
        ArtifactRules.validateExpectedRevision(command.expectedRevision());

        return mutations.execute(draftWrite(command.problemId(), command.expectedRevision(),
                command.operatorId(), command.operatorAccount(), command.requestId(),
                "ARTIFACT_DELETE", () -> ProblemAuditEntry.artifactDeleted(command.operatorId(),
                        command.operatorAccount(), command.problemId(), command.requestId())),
                draftId -> {
                    ArtifactManifest current = requireLive(draftId, command.artifactId());
                    if (!manifests.deleteLive(draftId, current.id())) {
                        throw new ArtifactNotFoundException();
                    }
                    return new ArtifactDeletion(current.id(), command.expectedRevision() + 1);
                });
    }

    private ArtifactReorder reorderOrThrow(ReorderArtifactsCommand command) {
        ArtifactRules.validateExpectedRevision(command.expectedRevision());
        List<ReorderArtifactsCommand.Item> items = validatedItems(command.items());

        return mutations.execute(draftWrite(command.problemId(), command.expectedRevision(),
                command.operatorId(), command.operatorAccount(), command.requestId(),
                "ARTIFACT_ORDER", () -> ProblemAuditEntry.artifactReordered(command.operatorId(),
                        command.operatorAccount(), command.problemId(), command.requestId())),
                new RevisionCheckedDraftMutation.Operation<ArtifactReorder>() {
                    @Override
                    public ArtifactReorder apply(long draftId) {
                        for (ReorderArtifactsCommand.Item item : items) {
                            long artifactId = parseArtifactId(item.artifactId());
                            requireLive(draftId, artifactId);
                            if (!manifests.updateDisplayOrder(draftId, artifactId, item.displayOrder())) {
                                throw new ArtifactNotFoundException();
                            }
                        }
                        return null;
                    }

                    @Override
                    public ArtifactReorder result(ArtifactReorder applied) {
                        return new ArtifactReorder(
                                List.copyOf(manifests.findLiveByProblemId(command.problemId())),
                                command.expectedRevision() + 1);
                    }
                });
    }

    private ArtifactManifest requireLive(long draftId, long artifactId) {
        return manifests.findLiveById(draftId, artifactId)
                .orElseThrow(ArtifactNotFoundException::new);
    }

    private static RevisionCheckedDraftMutation.Command draftWrite(long problemId,
                                                                   long expectedRevision,
                                                                   long operatorId,
                                                                   String operatorAccount,
                                                                   String requestId,
                                                                   String invalidationReason,
                                                                   java.util.function.Supplier<ProblemAuditEntry> successAudit) {
        return new RevisionCheckedDraftMutation.Command(problemId, expectedRevision, operatorId,
                operatorAccount, requestId, invalidationReason, successAudit);
    }

    /**
     * Rejects a payload that cannot describe an unambiguous final order: empty, duplicate
     * identifiers or a missing/out-of-range display order. Identifiers are parsed here so a
     * malformed one is a client error rather than a lookup miss.
     */
    private static List<ReorderArtifactsCommand.Item> validatedItems(
            List<ReorderArtifactsCommand.Item> items) {
        if (items == null || items.isEmpty()) {
            throw new InvalidArtifactException("At least one display-order item is required.");
        }
        Set<Long> seen = new HashSet<>();
        for (ReorderArtifactsCommand.Item item : items) {
            long artifactId = parseArtifactId(item.artifactId());
            if (!seen.add(artifactId)) {
                throw new InvalidArtifactException("An artifact is listed more than once.");
            }
            if (item.displayOrder() == null) {
                throw new InvalidArtifactException("displayOrder is required for every item.");
            }
            ArtifactRules.validateDisplayOrder(item.displayOrder());
        }
        return items;
    }

    private static long parseArtifactId(String raw) {
        try {
            long id = Long.parseLong(raw);
            if (id <= 0) {
                throw new NumberFormatException();
            }
            return id;
        } catch (NumberFormatException | NullPointerException invalid) {
            throw new InvalidArtifactException("Invalid test-data identifier.");
        }
    }

    private <T> T guarded(ProblemAuditEvent event, long problemId, long operatorId,
                          String operatorAccount, String requestId, java.util.function.Supplier<T> work) {
        try {
            return work.get();
        } catch (RuntimeException rejected) {
            String reason = rejectionReason(rejected);
            if (reason != null) {
                reject(event, problemId, operatorId, operatorAccount, requestId, reason);
            }
            throw rejected;
        }
    }

    private void reject(ProblemAuditEvent event, long problemId, long operatorId,
                        String operatorAccount, String requestId, String reason) {
        try {
            audit.record(ProblemAuditEntry.artifactMaintenanceRejected(event, operatorId,
                    operatorAccount, reason, problemId, requestId));
        } catch (RuntimeException ignored) {
            // The primary outcome is already determined; leave it untouched.
        }
    }

    /** Maps only the failures this use case can audit; {@code null} means "not a known rejection". */
    private static String rejectionReason(RuntimeException failure) {
        if (failure instanceof ArtifactTooLargeException) {
            return "SIZE";
        }
        if (failure instanceof InvalidArtifactException) {
            return "INVALID";
        }
        if (failure instanceof ArtifactStorageException) {
            return "STORAGE";
        }
        if (failure instanceof DraftArtifactSeam.DraftNotFoundException) {
            return "NOT_FOUND";
        }
        if (failure instanceof ArtifactNotFoundException) {
            return "NOT_FOUND";
        }
        if (failure instanceof DraftArtifactSeam.RevisionConflictException) {
            return "REVISION";
        }
        return null;
    }
}
