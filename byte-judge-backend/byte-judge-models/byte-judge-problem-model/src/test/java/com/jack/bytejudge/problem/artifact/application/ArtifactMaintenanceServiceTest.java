package com.jack.bytejudge.problem.artifact.application;

import com.jack.bytejudge.problem.artifact.application.command.DeleteArtifactCommand;
import com.jack.bytejudge.problem.artifact.application.command.ReorderArtifactsCommand;
import com.jack.bytejudge.problem.artifact.application.command.ReplaceArtifactCommand;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactUnitOfWork;
import com.jack.bytejudge.problem.artifact.application.port.DraftArtifactSeam;
import com.jack.bytejudge.problem.artifact.application.port.RevisionCheckedDraftMutation;
import com.jack.bytejudge.problem.artifact.application.result.ArtifactChange;
import com.jack.bytejudge.problem.artifact.application.result.ArtifactDeletion;
import com.jack.bytejudge.problem.artifact.application.result.ArtifactReorder;
import com.jack.bytejudge.problem.artifact.domain.ArtifactNotFoundException;
import com.jack.bytejudge.problem.artifact.domain.ArtifactRules;
import com.jack.bytejudge.problem.artifact.domain.ArtifactTooLargeException;
import com.jack.bytejudge.problem.artifact.domain.InvalidArtifactException;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.artifact.domain.model.ProblemArtifact;
import com.jack.bytejudge.problem.artifact.domain.repository.ArtifactManifestRepository;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEvent;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditOutcome;
import com.jack.bytejudge.problem.validation.application.port.DraftValidationInvalidator;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArtifactMaintenanceServiceTest {
    private static final byte[] CONTENT = "1 2\n".getBytes(StandardCharsets.UTF_8);
    private static final String DIGEST = "b".repeat(64);
    private static final ArtifactManifest EXISTING = new ArtifactManifest(42L, "a".repeat(64), 7L,
            "old.in", ArtifactKind.SAMPLE_INPUT, 1, 5);

    private final List<String> events = new ArrayList<>();
    private final FakeUnitOfWork unitOfWork = new FakeUnitOfWork();
    private final FakeStore store = new FakeStore(unitOfWork, events);
    private final FakeManifests manifests = new FakeManifests(events, EXISTING);
    private final FakeSeam drafts = new FakeSeam(events);
    private final RecordingAudit audit = new RecordingAudit(events);
    private final RecordingInvalidator invalidator = new RecordingInvalidator(events);
    private final RevisionCheckedDraftMutation mutations = new DefaultRevisionCheckedDraftMutation(
            drafts, unitOfWork, invalidator, audit);
    private final ArtifactMaintenanceService service = new ArtifactMaintenanceService(store,
            manifests, mutations, audit);

    @Test
    void replacementStoresOutsideTheTransactionThenKeepsTheSlotAndAdvances() {
        ArtifactChange change = service.replace(replaceCommand(3, CONTENT.length, "new.in"));

        assertThat(store.seenInTransaction).isFalse();
        assertThat(events).containsExactly("store", "lock", "find", "updateContent", "advance",
                "invalidate:ARTIFACT_REPLACE", "audit");
        assertThat(change).isEqualTo(new ArtifactChange(42L, DIGEST, CONTENT.length, "new.in",
                ArtifactKind.SAMPLE_INPUT, 1, 5, 4L));
        assertThat(manifests.updatedDigest).isEqualTo(DIGEST);
        assertThat(manifests.updatedFileName).isEqualTo("new.in");
        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.ARTIFACT_REPLACE);
            assertThat(entry.outcome()).isEqualTo(ProblemAuditOutcome.SUCCESS);
            assertThat(entry.reason()).isEqualTo("REPLACED");
            assertThat(entry.problemId()).isEqualTo(1L);
            assertThat(entry.requestId()).isEqualTo("request-1");
        });
    }

    @Test
    void anOversizeReplacementIsRejectedBeforeAnyStorage() {
        assertThatThrownBy(() -> service.replace(
                replaceCommand(3, ArtifactRules.MAX_BYTES + 1, "big.in")))
                .isInstanceOf(ArtifactTooLargeException.class);

        assertThat(store.calls).isZero();
        assertThat(events).containsExactly("audit");
        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("SIZE"));
    }

    @Test
    void aStaleRevisionOnReplaceIsAuditedAndNothingIsWritten() {
        drafts.lockFailure = new DraftArtifactSeam.RevisionConflictException();

        assertThatThrownBy(() -> service.replace(replaceCommand(2, CONTENT.length, "new.in")))
                .isInstanceOf(DraftArtifactSeam.RevisionConflictException.class);

        assertThat(manifests.updatedDigest).isNull();
        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("REVISION"));
    }

    @Test
    void replacingAnUnknownArtifactIsNotFoundAndNothingIsWritten() {
        manifests.existing = Optional.empty();

        assertThatThrownBy(() -> service.replace(replaceCommand(3, CONTENT.length, "new.in")))
                .isInstanceOf(ArtifactNotFoundException.class);

        assertThat(manifests.updatedDigest).isNull();
        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.ARTIFACT_REPLACE);
            assertThat(entry.reason()).isEqualTo("NOT_FOUND");
        });
    }

    @Test
    void deletionPhysicallyRemovesTheSlotWithoutTouchingTheVolume() {
        ArtifactDeletion deletion = service.delete(new DeleteArtifactCommand(1L, 42L, 3L, 9L,
                "admin", "request-1"));

        assertThat(store.calls).isZero();
        assertThat(events).containsExactly("lock", "find", "deleteLive", "advance",
                "invalidate:ARTIFACT_DELETE", "audit");
        assertThat(deletion).isEqualTo(new ArtifactDeletion(42L, 4L));
        assertThat(manifests.deletedId).isEqualTo(42L);
        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.event()).isEqualTo(ProblemAuditEvent.ARTIFACT_DELETE));
    }

    @Test
    void reorderingAppliesEveryItemInOneTransactionAndReturnsTheNewOrder() {
        manifests.manifests = List.of(
                new ArtifactManifest(7L, "c".repeat(64), 1L, "b.in", ArtifactKind.SAMPLE_INPUT, 2, 0),
                EXISTING);
        ArtifactReorder reorder = service.reorder(new ReorderArtifactsCommand(1L, 3L,
                List.of(new ReorderArtifactsCommand.Item("7", 0),
                        new ReorderArtifactsCommand.Item("42", 9)),
                9L, "admin", "request-1"));

        assertThat(events).containsExactly("lock", "find", "updateDisplayOrder", "find",
                "updateDisplayOrder", "advance", "invalidate:ARTIFACT_ORDER", "audit", "list");
        assertThat(reorder.revision()).isEqualTo(4L);
        assertThat(reorder.artifacts()).isEqualTo(manifests.manifests);
        assertThat(manifests.displayOrders).containsExactly(0, 9);
    }

    @Test
    void anEmptyOrDuplicatedReorderPayloadIsRejectedBeforeTheTransaction() {
        assertThatThrownBy(() -> service.reorder(new ReorderArtifactsCommand(1L, 3L, List.of(),
                9L, "admin", "request-1")))
                .isInstanceOf(InvalidArtifactException.class);
        assertThatThrownBy(() -> service.reorder(new ReorderArtifactsCommand(1L, 3L,
                List.of(new ReorderArtifactsCommand.Item("42", 0),
                        new ReorderArtifactsCommand.Item("42", 1)),
                9L, "admin", "request-1")))
                .isInstanceOf(InvalidArtifactException.class);
        assertThatThrownBy(() -> service.reorder(new ReorderArtifactsCommand(1L, 3L,
                List.of(new ReorderArtifactsCommand.Item("42", null)),
                9L, "admin", "request-1")))
                .isInstanceOf(InvalidArtifactException.class);
        assertThatThrownBy(() -> service.reorder(new ReorderArtifactsCommand(1L, 3L,
                List.of(new ReorderArtifactsCommand.Item("42", ArtifactRules.MAX_DISPLAY_ORDER + 1)),
                9L, "admin", "request-1")))
                .isInstanceOf(InvalidArtifactException.class);

        assertThat(events).doesNotContain("lock");
        assertThat(audit.entries).hasSize(4)
                .allSatisfy(entry -> assertThat(entry.reason()).isEqualTo("INVALID"));
    }

    @Test
    void reorderingAnArtifactOutsideTheDraftIsNotFound() {
        manifests.existing = Optional.empty();

        assertThatThrownBy(() -> service.reorder(new ReorderArtifactsCommand(1L, 3L,
                List.of(new ReorderArtifactsCommand.Item("42", 0)), 9L, "admin", "request-1")))
                .isInstanceOf(ArtifactNotFoundException.class);

        assertThat(manifests.displayOrders).isEmpty();
        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("NOT_FOUND"));
    }

    @Test
    void aLostRevisionRaceAfterTheManifestChangeIsReportedAsAConflict() {
        drafts.advanceResult = false;

        assertThatThrownBy(() -> service.delete(new DeleteArtifactCommand(1L, 42L, 3L, 9L,
                "admin", "request-1")))
                .isInstanceOf(DraftArtifactSeam.RevisionConflictException.class);

        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("REVISION"));
    }

    private static ReplaceArtifactCommand replaceCommand(long expectedRevision, long declaredSize,
                                                         String fileName) {
        InputStream content = new ByteArrayInputStream(CONTENT);
        return new ReplaceArtifactCommand(1L, 42L, expectedRevision, declaredSize, fileName, content,
                9L, "admin", "request-1");
    }

    private static final class FakeUnitOfWork implements ArtifactUnitOfWork {
        private boolean inTransaction;

        @Override
        public <T> T execute(Supplier<T> work) {
            inTransaction = true;
            try {
                return work.get();
            } finally {
                inTransaction = false;
            }
        }
    }

    private static final class FakeStore implements ArtifactStore {
        private final FakeUnitOfWork unitOfWork;
        private final List<String> events;
        private boolean seenInTransaction;
        private int calls;

        private FakeStore(FakeUnitOfWork unitOfWork, List<String> events) {
            this.unitOfWork = unitOfWork;
            this.events = events;
        }

        @Override
        public StoredArtifact store(InputStream content) {
            calls++;
            events.add("store");
            seenInTransaction = unitOfWork.inTransaction;
            return new StoredArtifact(DIGEST, CONTENT.length);
        }

        @Override
        public byte[] read(String contentDigest, long expectedByteSize) {
            throw new UnsupportedOperationException("read is not used by this test");
        }
    }

    private static final class FakeManifests implements ArtifactManifestRepository {
        private final List<String> events;
        private Optional<ArtifactManifest> existing;
        private List<ArtifactManifest> manifests = List.of();
        private final List<Integer> displayOrders = new ArrayList<>();
        private String updatedDigest;
        private String updatedFileName;
        private Long deletedId;

        private FakeManifests(List<String> events, ArtifactManifest existing) {
            this.events = events;
            this.existing = Optional.of(existing);
        }

        @Override
        public boolean liveSlotExists(long draftId, ArtifactKind kind, int caseOrder) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean liveGroupExists(long draftId, ArtifactKind kind, int caseOrder) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int countLiveGroups(long draftId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long insert(ProblemArtifact artifact) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ArtifactManifest> findLiveByProblemId(long problemId) {
            events.add("list");
            return manifests;
        }

        @Override
        public Optional<ArtifactManifest> findLiveById(long draftId, long artifactId) {
            events.add("find");
            return existing;
        }

        @Override
        public List<ArtifactManifest> findLiveByDraftId(long draftId) {
            return manifests;
        }

        @Override
        public boolean updateContent(long draftId, long artifactId, String contentDigest,
                                     long byteSize, String fileName) {
            events.add("updateContent");
            updatedDigest = contentDigest;
            updatedFileName = fileName;
            return true;
        }

        @Override
        public boolean deleteLive(long draftId, long artifactId) {
            events.add("deleteLive");
            deletedId = artifactId;
            return true;
        }

        @Override
        public boolean updateDisplayOrder(long draftId, long artifactId, int displayOrder) {
            events.add("updateDisplayOrder");
            displayOrders.add(displayOrder);
            return true;
        }
    }

    private static final class FakeSeam implements DraftArtifactSeam {
        private final List<String> events;
        private RuntimeException lockFailure;
        private boolean advanceResult = true;

        private FakeSeam(List<String> events) {
            this.events = events;
        }

        @Override
        public long lockForArtifact(long problemId, long expectedRevision) {
            events.add("lock");
            if (lockFailure != null) {
                throw lockFailure;
            }
            return 77L;
        }

        @Override
        public boolean advanceRevision(long draftId, long expectedRevision) {
            events.add("advance");
            return advanceResult;
        }
    }

    private static final class RecordingAudit implements ProblemAudit {
        private final List<String> events;
        private final List<ProblemAuditEntry> entries = new ArrayList<>();

        private RecordingAudit(List<String> events) {
            this.events = events;
        }

        @Override
        public void record(ProblemAuditEntry entry) {
            events.add("audit");
            entries.add(entry);
        }
    }

    private static final class RecordingInvalidator implements DraftValidationInvalidator {
        private final List<String> events;

        private RecordingInvalidator(List<String> events) {
            this.events = events;
        }

        @Override
        public void invalidateDraft(long problemId, long draftId, long operatorId,
                                    String operatorAccount, String requestId, String reason) {
            events.add("invalidate:" + reason);
        }
    }
}
