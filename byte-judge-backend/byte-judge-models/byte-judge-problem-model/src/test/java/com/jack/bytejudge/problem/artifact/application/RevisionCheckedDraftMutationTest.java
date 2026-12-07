package com.jack.bytejudge.problem.artifact.application;

import com.jack.bytejudge.problem.artifact.application.port.ArtifactUnitOfWork;
import com.jack.bytejudge.problem.artifact.application.port.DraftArtifactSeam;
import com.jack.bytejudge.problem.artifact.application.port.RevisionCheckedDraftMutation;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEvent;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditOutcome;
import com.jack.bytejudge.problem.validation.application.port.DraftValidationInvalidator;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RevisionCheckedDraftMutationTest {

    private final List<String> events = new ArrayList<>();
    private final FakeUnitOfWork unitOfWork = new FakeUnitOfWork(events);
    private final FakeSeam drafts = new FakeSeam(events);
    private final RecordingInvalidator invalidator = new RecordingInvalidator(events);
    private final RecordingAudit audit = new RecordingAudit(events);
    private final DefaultRevisionCheckedDraftMutation mutations =
            new DefaultRevisionCheckedDraftMutation(drafts, unitOfWork, invalidator, audit);

    private final RevisionCheckedDraftMutation.Command command =
            new RevisionCheckedDraftMutation.Command(11L, 3L, 9L, "admin", "request-1",
                    "ARTIFACT_UPLOAD", () -> ProblemAuditEntry.artifactUploaded(9L, "admin", 11L,
                    "request-1"));

    @Test
    void appliesTheSharedProtocolInOneTransaction() {
        String result = mutations.execute(command, draftId -> {
            events.add("mutation:" + draftId);
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(events).containsExactly("begin", "lock", "mutation:77", "advance", "invalidate",
                "audit", "commit");
        assertThat(drafts.lockedProblemId).isEqualTo(11L);
        assertThat(drafts.lockedRevision).isEqualTo(3L);
        assertThat(drafts.advancedDraftId).isEqualTo(77L);
        assertThat(drafts.advancedRevision).isEqualTo(3L);
        assertThat(invalidator.calls).containsExactly("11:77:9:admin:request-1:ARTIFACT_UPLOAD");
        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.ARTIFACT_UPLOAD);
            assertThat(entry.outcome()).isEqualTo(ProblemAuditOutcome.SUCCESS);
            assertThat(entry.reason()).isEqualTo("REGISTERED");
            assertThat(entry.problemId()).isEqualTo(11L);
            assertThat(entry.requestId()).isEqualTo("request-1");
        });
    }

    @Test
    void aFailedOperationStopsBeforeAdvanceInvalidationAndSuccessAudit() {
        IllegalStateException failure = new IllegalStateException("manifest conflict");

        assertThatThrownBy(() -> mutations.execute(command, draftId -> {
            events.add("mutation");
            throw failure;
        })).isSameAs(failure);

        assertThat(events).containsExactly("begin", "lock", "mutation", "rollback");
        assertThat(drafts.advanceCalls).isZero();
        assertThat(invalidator.calls).isEmpty();
        assertThat(audit.entries).isEmpty();
    }

    @Test
    void aLockConflictNeverRunsTheOperationOrItsAudit() {
        drafts.lockFailure = new DraftArtifactSeam.RevisionConflictException();

        assertThatThrownBy(() -> mutations.execute(command, draftId -> {
            events.add("mutation");
            return null;
        })).isInstanceOf(DraftArtifactSeam.RevisionConflictException.class);

        assertThat(events).containsExactly("begin", "lock", "rollback");
        assertThat(drafts.advanceCalls).isZero();
        assertThat(invalidator.calls).isEmpty();
        assertThat(audit.entries).isEmpty();
    }

    @Test
    void anAdvanceConflictStopsBeforeInvalidationAndSuccessAudit() {
        drafts.advanceResult = false;

        assertThatThrownBy(() -> mutations.execute(command, draftId -> {
            events.add("mutation");
            return null;
        })).isInstanceOf(DraftArtifactSeam.RevisionConflictException.class);

        assertThat(events).containsExactly("begin", "lock", "mutation", "advance", "rollback");
        assertThat(invalidator.calls).isEmpty();
        assertThat(audit.entries).isEmpty();
    }

    private static final class FakeUnitOfWork implements ArtifactUnitOfWork {
        private final List<String> events;

        private FakeUnitOfWork(List<String> events) {
            this.events = events;
        }

        @Override
        public <T> T execute(Supplier<T> work) {
            events.add("begin");
            try {
                T result = work.get();
                events.add("commit");
                return result;
            } catch (RuntimeException failure) {
                events.add("rollback");
                throw failure;
            }
        }
    }

    private static final class FakeSeam implements DraftArtifactSeam {
        private final List<String> events;
        private RuntimeException lockFailure;
        private boolean advanceResult = true;
        private long lockedProblemId;
        private long lockedRevision;
        private long advancedDraftId;
        private long advancedRevision;
        private int advanceCalls;

        private FakeSeam(List<String> events) {
            this.events = events;
        }

        @Override
        public long lockForArtifact(long problemId, long expectedRevision) {
            events.add("lock");
            lockedProblemId = problemId;
            lockedRevision = expectedRevision;
            if (lockFailure != null) {
                throw lockFailure;
            }
            return 77L;
        }

        @Override
        public boolean advanceRevision(long draftId, long expectedRevision) {
            events.add("advance");
            advanceCalls++;
            advancedDraftId = draftId;
            advancedRevision = expectedRevision;
            return advanceResult;
        }
    }

    private static final class RecordingInvalidator implements DraftValidationInvalidator {
        private final List<String> events;
        private final List<String> calls = new ArrayList<>();

        private RecordingInvalidator(List<String> events) {
            this.events = events;
        }

        @Override
        public void invalidateDraft(long problemId, long draftId, long operatorId,
                                    String operatorAccount, String requestId, String reason) {
            events.add("invalidate");
            calls.add(problemId + ":" + draftId + ":" + operatorId + ":" + operatorAccount + ":"
                    + requestId + ":" + reason);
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
}
