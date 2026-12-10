package com.jack.bytejudge.problem.program.application;

import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactUnitOfWork;
import com.jack.bytejudge.problem.artifact.application.port.DraftArtifactSeam;
import com.jack.bytejudge.problem.artifact.application.port.RevisionCheckedDraftMutation;
import com.jack.bytejudge.problem.artifact.application.DefaultRevisionCheckedDraftMutation;
import com.jack.bytejudge.problem.artifact.domain.ArtifactStorageException;
import com.jack.bytejudge.problem.artifact.domain.ArtifactTooLargeException;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEvent;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditOutcome;
import com.jack.bytejudge.problem.program.application.command.DeleteProgramCommand;
import com.jack.bytejudge.problem.program.application.command.RegisterProgramCommand;
import com.jack.bytejudge.problem.program.application.command.ReplaceProgramCommand;
import com.jack.bytejudge.problem.program.application.result.ProgramReceipt;
import com.jack.bytejudge.problem.program.domain.InvalidProgramException;
import com.jack.bytejudge.problem.program.domain.ProgramNotFoundException;
import com.jack.bytejudge.problem.program.domain.ProgramRules;
import com.jack.bytejudge.problem.program.domain.ProgramSlotOccupiedException;
import com.jack.bytejudge.problem.program.domain.ProgramTooLargeException;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.validation.application.port.DraftValidationInvalidator;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Exercises the three program use cases through the real shared mutation protocol; the migration
 * and repository tests cover the SQL constraints and the unique slot key.
 */
class DraftProgramServiceTest {
    private static final byte[] CONTENT = "class Validation {}\n".getBytes(StandardCharsets.UTF_8);
    private static final String DIGEST = "a".repeat(64);

    private final List<String> events = new ArrayList<>();
    private final FakeUnitOfWork unitOfWork = new FakeUnitOfWork();
    private final FakeStore store = new FakeStore(unitOfWork, events);
    private final FakePrograms programs = new FakePrograms(events);
    private final FakeSeam drafts = new FakeSeam(events);
    private final RecordingAudit audit = new RecordingAudit(events);
    private final RecordingInvalidator invalidator = new RecordingInvalidator(events);
    private final RevisionCheckedDraftMutation mutations = new DefaultRevisionCheckedDraftMutation(
            drafts, unitOfWork, invalidator, audit);
    private final DraftProgramService service = new DraftProgramService(store, programs, mutations,
            audit);

    @Test
    void registrationStoresOutsideTheTransactionAndAdvancesTheRevisionByOne() {
        ProgramReceipt receipt = service.register(register(1L, 10L, "JAVA_21", CONTENT.length,
                "Validation.java"));

        assertThat(store.seenInTransaction).isFalse();
        assertThat(events).containsExactly("store", "lock", "insert", "advance",
                "invalidate:PROGRAM_UPLOAD", "audit");
        assertThat(receipt).isEqualTo(new ProgramReceipt("JAVA_21", DIGEST, CONTENT.length,
                "Validation.java", 11L));
        assertThat(programs.inserted.draftId()).isEqualTo(77L);
        assertThat(programs.inserted.language()).isEqualTo(ValidationLanguage.JAVA_21);
        assertThat(programs.inserted.operatorId()).isEqualTo(9L);
        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.PROGRAM_UPLOAD);
            assertThat(entry.outcome()).isEqualTo(ProblemAuditOutcome.SUCCESS);
            assertThat(entry.reason()).isEqualTo("REGISTERED");
            assertThat(entry.problemId()).isEqualTo(1L);
            assertThat(entry.operatorId()).isEqualTo(9L);
            assertThat(entry.requestId()).isEqualTo("request-1");
        });
    }

    @Test
    void aDeclaredOversizeIsRejectedBeforeStorageAndAuditedAsSize() {
        assertThatThrownBy(() -> service.register(register(1L, 10L, "JAVA_21",
                ProgramRules.MAX_BYTES + 1, "Validation.java")))
                .isInstanceOf(ProgramTooLargeException.class);

        assertThat(store.calls).isZero();
        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.PROGRAM_UPLOAD);
            assertThat(entry.outcome()).isEqualTo(ProblemAuditOutcome.REJECTED);
            assertThat(entry.reason()).isEqualTo("SIZE");
        });
    }

    @Test
    void anEmptyProgramIsRejectedBecauseItCannotVerifyAnything() {
        assertThatThrownBy(() -> service.register(register(1L, 10L, "JAVA_21", 0, "Empty.java")))
                .isInstanceOf(InvalidProgramException.class);

        assertThat(store.calls).isZero();
        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("INVALID"));
    }

    @Test
    void aLanguageOtherThanJava21IsRejectedBeforeStorage() {
        assertThatThrownBy(() -> service.register(register(1L, 10L, "JAVA_8", CONTENT.length,
                "Validation.java")))
                .isInstanceOf(com.jack.bytejudge.problem.admin.domain.DraftValidationException.class);

        assertThat(store.calls).isZero();
        assertThat(programs.inserted).isNull();
        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("INVALID"));
    }

    @Test
    void anOccupiedSlotIsAnExplicitRejectionNotASilentReplacement() {
        programs.existing = true;

        assertThatThrownBy(() -> service.register(register(1L, 10L, "JAVA_21", CONTENT.length,
                "Validation.java")))
                .isInstanceOf(ProgramSlotOccupiedException.class);

        assertThat(events).containsExactly("store", "lock", "audit");
        assertThat(programs.inserted).isNull();
        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("SLOT"));
    }

    @Test
    void aStaleRevisionIsAuditedAsAConflictAndNothingIsWritten() {
        drafts.lockFailure = new DraftArtifactSeam.RevisionConflictException();

        assertThatThrownBy(() -> service.register(register(1L, 10L, "JAVA_21", CONTENT.length,
                "Validation.java")))
                .isInstanceOf(DraftArtifactSeam.RevisionConflictException.class);

        assertThat(programs.inserted).isNull();
        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("REVISION"));
    }

    @Test
    void aLostRevisionRaceAfterTheInsertIsReportedAsAConflict() {
        drafts.advanceResult = false;

        assertThatThrownBy(() -> service.register(register(1L, 10L, "JAVA_21", CONTENT.length,
                "Validation.java")))
                .isInstanceOf(DraftArtifactSeam.RevisionConflictException.class);

        assertThat(events).containsExactly("store", "lock", "insert", "advance", "audit");
        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("REVISION"));
    }

    @Test
    void aMissingDraftIsAuditedAsNotFound() {
        drafts.lockFailure = new DraftArtifactSeam.DraftNotFoundException();

        assertThatThrownBy(() -> service.register(register(1L, 10L, "JAVA_21", CONTENT.length,
                "Validation.java")))
                .isInstanceOf(DraftArtifactSeam.DraftNotFoundException.class);

        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("NOT_FOUND"));
    }

    @Test
    void aBodyThatExceedsTheStreamBoundIsClassifiedAsSize() {
        store.failure = new ArtifactTooLargeException(ProgramRules.MAX_BYTES);

        assertThatThrownBy(() -> service.register(register(1L, 10L, "JAVA_21", 10, "Liar.java")))
                .isInstanceOf(ArtifactTooLargeException.class);

        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("SIZE"));
    }

    @Test
    void aStorageOutageIsClassifiedAsStorage() {
        store.failure = new ArtifactStorageException("volume unavailable");

        assertThatThrownBy(() -> service.register(register(1L, 10L, "JAVA_21", CONTENT.length,
                "Validation.java")))
                .isInstanceOf(ArtifactStorageException.class);

        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("STORAGE"));
    }

    @Test
    void replacementKeepsTheSlotAndAdvancesTheRevisionByOne() {
        programs.existing = true;
        ProgramReceipt receipt = service.replace(replace(1L, 12L, "JAVA_21", CONTENT.length,
                "Rewritten.java"));

        assertThat(events).containsExactly("store", "lock", "replace", "advance",
                "invalidate:PROGRAM_REPLACE", "audit");
        assertThat(receipt).isEqualTo(new ProgramReceipt("JAVA_21", DIGEST, CONTENT.length,
                "Rewritten.java", 13L));
        assertThat(programs.replacedLanguage).isEqualTo(ValidationLanguage.JAVA_21);
        assertThat(programs.replacedById).isEqualTo(9L);
        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.PROGRAM_REPLACE);
            assertThat(entry.reason()).isEqualTo("REPLACED");
        });
    }

    @Test
    void replacingAMissingProgramIsNotFound() {
        assertThatThrownBy(() -> service.replace(replace(1L, 12L, "JAVA_21", CONTENT.length,
                "Rewritten.java")))
                .isInstanceOf(ProgramNotFoundException.class);

        assertThat(events).containsExactly("store", "lock", "replace", "audit");
        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.PROGRAM_REPLACE);
            assertThat(entry.reason()).isEqualTo("NOT_FOUND");
        });
    }

    @Test
    void deletionFreesTheSlotWithoutTouchingStoredBytes() {
        programs.existing = true;
        ProgramReceipt deletion = service.delete(new DeleteProgramCommand(1L, 14L, "JAVA_21", 9L,
                "admin", "request-1"));

        assertThat(events).containsExactly("lock", "delete", "advance",
                "invalidate:PROGRAM_DELETE", "audit");
        assertThat(store.calls).isZero();
        assertThat(deletion).isEqualTo(new ProgramReceipt("JAVA_21", DIGEST, 4L,
                "Validation.java", 15L));
        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.PROGRAM_DELETE);
            assertThat(entry.outcome()).isEqualTo(ProblemAuditOutcome.SUCCESS);
            assertThat(entry.reason()).isEqualTo("DELETED");
        });
    }

    @Test
    void deletingAMissingProgramIsNotFound() {
        assertThatThrownBy(() -> service.delete(new DeleteProgramCommand(1L, 14L, "JAVA_21", 9L,
                "admin", "request-1")))
                .isInstanceOf(ProgramNotFoundException.class);

        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.PROGRAM_DELETE);
            assertThat(entry.reason()).isEqualTo("NOT_FOUND");
        });
    }

    @Test
    void deletingWithAStaleRevisionWritesNothing() {
        drafts.lockFailure = new DraftArtifactSeam.RevisionConflictException();

        assertThatThrownBy(() -> service.delete(new DeleteProgramCommand(1L, 14L, "JAVA_21", 9L,
                "admin", "request-1")))
                .isInstanceOf(DraftArtifactSeam.RevisionConflictException.class);

        assertThat(events).containsExactly("lock", "audit");
        assertThat(audit.entries).singleElement()
                .satisfies(entry -> assertThat(entry.reason()).isEqualTo("REVISION"));
    }

    private static RegisterProgramCommand register(long problemId, long expectedRevision,
                                                   String language, long declaredSize,
                                                   String fileName) {
        InputStream content = new ByteArrayInputStream(CONTENT);
        return new RegisterProgramCommand(problemId, expectedRevision, language, declaredSize,
                fileName, content, 9L, "admin", "request-1");
    }

    private static ReplaceProgramCommand replace(long problemId, long expectedRevision,
                                                 String language, long declaredSize,
                                                 String fileName) {
        InputStream content = new ByteArrayInputStream(CONTENT);
        return new ReplaceProgramCommand(problemId, expectedRevision, language, declaredSize,
                fileName, content, 9L, "admin", "request-1");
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
        private RuntimeException failure;

        private FakeStore(FakeUnitOfWork unitOfWork, List<String> events) {
            this.unitOfWork = unitOfWork;
            this.events = events;
        }

        @Override
        public StoredArtifact store(InputStream content) {
            calls++;
            events.add("store");
            seenInTransaction = unitOfWork.inTransaction;
            if (failure != null) {
                throw failure;
            }
            return new StoredArtifact(DIGEST, CONTENT.length);
        }

        @Override
        public byte[] read(String contentDigest, long expectedByteSize) {
            throw new UnsupportedOperationException("read is not used by this test");
        }
    }

    private static final class FakePrograms implements DraftProgramRepository {
        private final List<String> events;
        /** Whether the draft already holds a program for the language. */
        private boolean existing;
        private NewProgram inserted;
        private ValidationLanguage replacedLanguage;
        private long replacedById;

        private FakePrograms(List<String> events) {
            this.events = events;
        }

        @Override
        public java.util.Optional<DraftProgram> find(long draftId, ValidationLanguage language) {
            return existing
                    ? java.util.Optional.of(new DraftProgram(31L, draftId, language, DIGEST, 4L,
                            "Validation.java", null))
                    : java.util.Optional.empty();
        }

        @Override
        public List<DraftProgram> findByDraftId(long draftId) {
            return List.of();
        }

        @Override
        public long insert(NewProgram program) {
            events.add("insert");
            inserted = program;
            return 31L;
        }

        @Override
        public boolean replaceContent(long draftId, ValidationLanguage language, String contentDigest,
                                      long byteSize, String fileName, long updatedById) {
            events.add("replace");
            if (!existing) {
                return false;
            }
            replacedLanguage = language;
            replacedById = updatedById;
            return true;
        }

        @Override
        public boolean delete(long draftId, ValidationLanguage language) {
            events.add("delete");
            return existing;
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
