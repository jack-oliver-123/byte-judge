package com.jack.bytejudge.problem.validation.application;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.problem.admin.application.AdminActor;
import com.jack.bytejudge.problem.admin.domain.DraftValidationException;
import com.jack.bytejudge.problem.admin.domain.model.Difficulty;
import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.admin.domain.model.ProblemDetailRecord;
import com.jack.bytejudge.problem.admin.domain.model.ProblemDraft;
import com.jack.bytejudge.problem.admin.domain.model.ProblemStatus;
import com.jack.bytejudge.problem.admin.domain.repository.ProblemDraftRepository;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.artifact.domain.repository.ArtifactManifestRepository;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEvent;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.validation.application.command.StartValidationCommand;
import com.jack.bytejudge.problem.validation.application.result.StartedValidation;
import com.jack.bytejudge.problem.validation.application.command.WriteValidationResultCommand;
import com.jack.bytejudge.problem.validation.application.port.ValidationExecution;
import com.jack.bytejudge.problem.validation.application.port.ValidationExecutor;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.CaseVerdict;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.NewValidationCaseResult;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.NewValidationRound;
import com.jack.bytejudge.problem.validation.application.port.ValidationUnitOfWork;
import com.jack.bytejudge.problem.validation.domain.InvalidValidationResultException;
import com.jack.bytejudge.problem.validation.domain.ValidationProgramMissingException;
import com.jack.bytejudge.problem.validation.domain.ValidationVersionConflictException;
import com.jack.bytejudge.problem.validation.domain.model.ValidationCaseResult;
import com.jack.bytejudge.problem.validation.domain.model.ValidationContentDigest;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import com.jack.bytejudge.problem.validation.domain.model.ValidationRound;
import com.jack.bytejudge.problem.validation.domain.model.ValidationStatus;
import com.jack.bytejudge.problem.validation.domain.model.ValidationVerdict;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Exercises D3's state machine without a container; the migration test covers SQL constraints. */
class ValidationServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");
    private static final AdminActor ACTOR = new AdminActor(9L, "admin");
    private static final String ENV = "java-21-local";
    private static final String HASH = "a".repeat(64);
    private static final String PROGRAM_DIGEST = "c".repeat(64);

    private final FakeDrafts drafts = new FakeDrafts();
    private final FakeManifests manifests = new FakeManifests();
    private final FakePrograms programs = new FakePrograms();
    private final FakeRounds rounds = new FakeRounds();
    private final RecordingExecutor executor = new RecordingExecutor();
    private final RecordingAudit audit = new RecordingAudit();
    private final ValidationService service = new ValidationService(drafts, manifests, programs,
            rounds, executor, new DirectUnitOfWork(), audit, new FixedIdentifiers(),
            Clock.fixed(NOW, ZoneOffset.UTC));
    private final FailingExecutor failingExecutor = new FailingExecutor();
    private final ValidationService failingService = new ValidationService(drafts, manifests,
            programs, rounds, failingExecutor, new DirectUnitOfWork(), audit, new FixedIdentifiers(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void startFreezesTheDraftAndDispatchesOnlyAfterTheRoundExists() {
        var started = start();

        assertThat(started.status()).isEqualTo(ValidationStatus.RUNNING);
        assertThat(rounds.rounds).hasSize(1);
        ValidationRound round = rounds.rounds.get(0);
        assertThat(round.status()).isEqualTo(ValidationStatus.RUNNING);
        assertThat(round.draftRevision()).isEqualTo(3L);
        assertThat(round.contentDigest()).isEqualTo(expectedDigest());
        assertThat(rounds.cases).hasSize(4);
        assertThat(rounds.cases).extracting(NewValidationCaseResult::caseNo)
                .containsExactly(1, 2, 3, 4);
        assertThat(executor.executions).singleElement().satisfies(execution -> {
            assertThat(execution.roundId()).isEqualTo(started.roundId());
            assertThat(execution.draftRevision()).isEqualTo(3L);
            assertThat(execution.contentDigest()).isEqualTo(expectedDigest());
            assertThat(execution.artifacts()).hasSize(4);
            assertThat(execution.programs()).singleElement().satisfies(program ->
                    assertThat(program.contentDigest()).isEqualTo(PROGRAM_DIGEST));
        });
        assertThat(audit.entries).singleElement()
                .extracting(ProblemAuditEntry::event).isEqualTo(ProblemAuditEvent.VALIDATION_START);
    }

    @Test
    void executorDispatchFailureEndsTheRoundFailedWithoutThrowingToHttp() {
        var started = failingService.start(new StartValidationCommand(11L, 3L, "JAVA_21", ENV,
                ACTOR, "r"));

        assertThat(started.status()).isEqualTo(ValidationStatus.FAILED);
        assertThat(failingExecutor.attempts).isEqualTo(1);
        ValidationRound round = rounds.rounds.get(0);
        assertThat(round.status()).isEqualTo(ValidationStatus.FAILED);
        assertThat(round.finishedAt()).isEqualTo(NOW);
        assertThat(round.failureReason()).isEqualTo("EXECUTOR_UNAVAILABLE");
        assertThat(round.failureReason()).hasSizeLessThanOrEqualTo(48);
        // The cases never ran: their verdicts stay NULL. The failure reason lives on the round
        // only, so no internal detail is duplicated per case.
        assertThat(rounds.cases).hasSize(4);
        assertThat(rounds.findCaseResults(started.roundId()))
                .allSatisfy(c -> {
                    assertThat(c.verdict()).isNull();
                    assertThat(c.failureReason()).isNull();
                });
        assertThat(rounds.verdicts).isEmpty();
        assertThat(audit.entries).extracting(ProblemAuditEntry::event)
                .containsExactly(ProblemAuditEvent.VALIDATION_START, ProblemAuditEvent.VALIDATION_FAIL);
        assertThat(audit.entries).last().satisfies(entry -> {
            assertThat(entry.outcome()).isEqualTo(com.jack.bytejudge.problem.audit.domain.model.ProblemAuditOutcome.SUCCESS);
            assertThat(entry.reason()).isEqualTo("EXECUTOR_UNAVAILABLE");
        });
        assertThat(failingService.latest(11L).status()).isEqualTo("FAILED");
        assertThat(failingService.latest(11L).failureReason()).isEqualTo("EXECUTOR_UNAVAILABLE");
    }

    @Test
    void nonJava21IsRejectedBeforeAnyWrite() {
        assertThatThrownBy(() -> service.start(new StartValidationCommand(11L, 3L, "JAVA_8", ENV,
                ACTOR, "r"))).isInstanceOf(DraftValidationException.class);
        assertThat(rounds.rounds).isEmpty();
        assertThat(executor.executions).isEmpty();
    }

    @Test
    void aDraftWithoutTheLanguageProgramIsRejectedBeforeAnyRound() {
        programs.live.clear();

        assertThatThrownBy(this::start).isInstanceOf(ValidationProgramMissingException.class);

        assertThat(rounds.rounds).isEmpty();
        assertThat(executor.executions).isEmpty();
        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.VALIDATION_START);
            assertThat(entry.outcome()).isEqualTo(
                    com.jack.bytejudge.problem.audit.domain.model.ProblemAuditOutcome.REJECTED);
            assertThat(entry.reason()).isEqualTo("PROGRAM_MISSING");
            assertThat(entry.problemId()).isEqualTo(11L);
        });
    }

    @Test
    void replacingTheProgramWhileRunningInvalidatesTheLateResult() {
        long roundId = start().roundId();
        programs.live.set(0, new DraftProgram(31L, 22L, ValidationLanguage.JAVA_21,
                "d".repeat(64), 12L, "Validation.java", null));
        writeResult(roundId, "JAVA_21", ENV, null, verdicts(ValidationVerdict.AC));

        assertThat(rounds.find(roundId).orElseThrow().status()).isEqualTo(ValidationStatus.INVALIDATED);
        assertThat(rounds.verdicts).isEmpty();
        assertThat(audit.entries).extracting(ProblemAuditEntry::event)
                .containsExactly(ProblemAuditEvent.VALIDATION_START,
                        ProblemAuditEvent.VALIDATION_RESULT_REJECTED);
    }

    @Test
    void missingSampleOrHiddenDataIsRejectedWithoutARound() {
        manifests.liveByDraft.remove(0);
        assertThatThrownBy(this::start).isInstanceOf(DraftValidationException.class);
        assertThat(rounds.rounds).isEmpty();
        assertThat(executor.executions).isEmpty();
    }

    @Test
    void staleRevisionReturnsTheCurrentDigestAndWritesNothing() {
        assertThatThrownBy(() -> service.start(new StartValidationCommand(11L, 2L, "JAVA_21", ENV,
                ACTOR, "r")))
                .isInstanceOfSatisfying(ValidationVersionConflictException.class, conflict -> {
                    assertThat(conflict.currentRevision()).isEqualTo(3L);
                    assertThat(conflict.currentContentDigest()).isEqualTo(expectedDigest());
                });
        assertThat(rounds.rounds).isEmpty();
        assertThat(executor.executions).isEmpty();
    }

    @Test
    void allAcMakesTheRoundPassedAndPreservesPerCaseVerdicts() {
        long roundId = start().roundId();
        writeResult(roundId, "JAVA_21", ENV, null, verdicts(ValidationVerdict.AC));

        assertThat(rounds.rounds.get(0).status()).isEqualTo(ValidationStatus.PASSED);
        assertThat(rounds.rounds.get(0).resultSummary()).isEqualTo("ALL_AC");
        assertThat(rounds.verdicts).hasSize(4).allMatch(v -> v.verdict() == ValidationVerdict.AC);
        assertThat(audit.entries).extracting(ProblemAuditEntry::event)
                .containsExactly(ProblemAuditEvent.VALIDATION_START, ProblemAuditEvent.VALIDATION_PASS);
    }

    @Test
    void anyNonAcOrExecutionFailureMakesTheRoundFailed() {
        long roundId = start().roundId();
        var mixed = new ArrayList<>(verdicts(ValidationVerdict.AC));
        mixed.set(2, new CaseVerdict(3, ValidationVerdict.WA, "wrong answer", "WA on case 3"));
        writeResult(roundId, "JAVA_21", ENV, null, mixed);

        assertThat(rounds.rounds.get(0).status()).isEqualTo(ValidationStatus.FAILED);
        assertThat(rounds.verdicts).filteredOn(v -> v.verdict() == ValidationVerdict.WA)
                .singleElement().satisfies(v -> assertThat(v.failureReason()).isEqualTo("WA on case 3"));
        assertThat(audit.entries).extracting(ProblemAuditEntry::event)
                .containsExactly(ProblemAuditEvent.VALIDATION_START, ProblemAuditEvent.VALIDATION_FAIL);

        long second = start().roundId();
        writeResult(second, "JAVA_21", ENV, "sandbox crashed", verdicts(ValidationVerdict.AC));
        assertThat(rounds.find(second).orElseThrow().status()).isEqualTo(ValidationStatus.FAILED);
        assertThat(rounds.find(second).orElseThrow().failureReason()).isEqualTo("sandbox crashed");
    }

    @Test
    void draftingDuringRunningInvalidatesTheLateResult() {
        long roundId = start().roundId();
        drafts.revision = 4L;
        writeResult(roundId, "JAVA_21", ENV, null, verdicts(ValidationVerdict.AC));

        assertThat(rounds.find(roundId).orElseThrow().status()).isEqualTo(ValidationStatus.INVALIDATED);
        assertThat(rounds.verdicts).isEmpty();
        assertThat(audit.entries).extracting(ProblemAuditEntry::event)
                .containsExactly(ProblemAuditEvent.VALIDATION_START,
                        ProblemAuditEvent.VALIDATION_RESULT_REJECTED);
    }

    @Test
    void contentChangeInvalidatesTheLateResultEvenWhenTheRevisionIsUnchanged() {
        long roundId = start().roundId();
        drafts.content = DraftContent.titleOnly("Changed while running");
        writeResult(roundId, "JAVA_21", ENV, null, verdicts(ValidationVerdict.AC));

        assertThat(rounds.find(roundId).orElseThrow().status()).isEqualTo(ValidationStatus.INVALIDATED);
        assertThat(audit.entries).extracting(ProblemAuditEntry::event)
                .contains(ProblemAuditEvent.VALIDATION_RESULT_REJECTED);
    }

    @Test
    void mismatchedLanguageOrEnvironmentInvalidatesTheResult() {
        long first = start().roundId();
        writeResult(first, "JAVA_8", ENV, null, verdicts(ValidationVerdict.AC));
        assertThat(rounds.find(first).orElseThrow().status()).isEqualTo(ValidationStatus.INVALIDATED);

        long second = start().roundId();
        writeResult(second, "JAVA_21", "other-env", null, verdicts(ValidationVerdict.AC));
        assertThat(rounds.find(second).orElseThrow().status()).isEqualTo(ValidationStatus.INVALIDATED);
    }

    @Test
    void sameContentCanBeValidatedAgainWithDistinctRoundIds() {
        long first = start().roundId();
        writeResult(first, "JAVA_21", ENV, null, verdicts(ValidationVerdict.AC));
        long second = start().roundId();

        assertThat(second).isNotEqualTo(first);
        assertThat(rounds.rounds).hasSize(2);
        assertThat(rounds.rounds).extracting(ValidationRound::contentDigest)
                .containsOnly(expectedDigest());
        assertThat(rounds.cases).hasSize(8);
        assertThat(service.latest(11L).roundId()).isEqualTo(second);
    }

    @Test
    void invalidationEntryIsWrittenByTheSharedInvalidatorAndLatestReportsIt() {
        long roundId = start().roundId();
        writeResult(roundId, "JAVA_21", ENV, null, verdicts(ValidationVerdict.AC));
        new ValidationInvalidationService(rounds, new DirectUnitOfWork(), audit)
                .invalidateDraft(11L, 22L, 9L, "admin", "r", "DRAFT_SAVE");

        assertThat(rounds.find(roundId).orElseThrow().status()).isEqualTo(ValidationStatus.INVALIDATED);
        assertThat(service.invalidation(11L).invalidated()).isTrue();
        assertThat(service.invalidation(11L).reason()).isEqualTo("DRAFT_SAVE");
        assertThat(audit.entries).extracting(ProblemAuditEntry::event)
                .containsExactly(ProblemAuditEvent.VALIDATION_START, ProblemAuditEvent.VALIDATION_PASS,
                        ProblemAuditEvent.VALIDATION_INVALIDATE);
        assertThat(service.latest(11L).status()).isEqualTo("INVALIDATED");
    }

    @Test
    void unknownOrDuplicateOrNullCaseVerdictsAreRejectedWithoutChangingTheRound() {
        long first = start().roundId();
        var duplicate = new ArrayList<>(verdicts(ValidationVerdict.AC));
        duplicate.set(3, duplicate.get(2));
        assertThatThrownBy(() -> writeResult(first, "JAVA_21", ENV, null, duplicate))
                .isInstanceOf(InvalidValidationResultException.class);
        assertThat(rounds.find(first).orElseThrow().status()).isEqualTo(ValidationStatus.RUNNING);

        var unknown = new ArrayList<>(verdicts(ValidationVerdict.AC));
        unknown.set(3, new CaseVerdict(99, ValidationVerdict.AC, null, null));
        assertThatThrownBy(() -> writeResult(first, "JAVA_21", ENV, null, unknown))
                .isInstanceOf(InvalidValidationResultException.class);
        assertThat(rounds.find(first).orElseThrow().status()).isEqualTo(ValidationStatus.RUNNING);

        var nullVerdict = new ArrayList<>(verdicts(ValidationVerdict.AC));
        nullVerdict.set(3, new CaseVerdict(4, null, null, null));
        assertThatThrownBy(() -> writeResult(first, "JAVA_21", ENV, null, nullVerdict))
                .isInstanceOf(InvalidValidationResultException.class);
        assertThat(rounds.find(first).orElseThrow().status()).isEqualTo(ValidationStatus.RUNNING);
    }

    @Test
    void aPartialResultOnlyRecordsThePointsThatRanAndNeverPassesTheRound() {
        long roundId = start().roundId();
        // BR-04 stops at the first non-AC point: the remaining rows stay NULL and are not failures.
        var executed = verdicts(ValidationVerdict.AC).subList(0, 3);

        writeResult(roundId, "JAVA_21", ENV, null, executed);

        ValidationRound round = rounds.find(roundId).orElseThrow();
        assertThat(round.status()).isEqualTo(ValidationStatus.FAILED);
        assertThat(rounds.verdicts).hasSize(3);
        assertThat(rounds.findCaseResults(roundId)).filteredOn(c -> c.caseNo() == 4)
                .singleElement()
                .satisfies(c -> assertThat(c.verdict()).isNull());
    }

    @Test
    void aRoundLevelFailureWithoutVerdictsFinishesTheRoundFailed() {
        long roundId = start().roundId();

        writeResult(roundId, "JAVA_21", ENV, "CE: Main.java:4: error: ';' expected", List.of());

        ValidationRound round = rounds.find(roundId).orElseThrow();
        assertThat(round.status()).isEqualTo(ValidationStatus.FAILED);
        assertThat(round.failureReason()).isEqualTo("CE: Main.java:4: error: ';' expected");
        assertThat(rounds.verdicts).isEmpty();
        assertThat(audit.entries).extracting(ProblemAuditEntry::event)
                .containsExactly(ProblemAuditEvent.VALIDATION_START, ProblemAuditEvent.VALIDATION_FAIL);
    }

    @Test
    void aResultWithNeitherVerdictsNorAFailureReasonIsRejected() {
        long roundId = start().roundId();

        assertThatThrownBy(() -> writeResult(roundId, "JAVA_21", ENV, null, List.of()))
                .isInstanceOf(InvalidValidationResultException.class);
        assertThat(rounds.find(roundId).orElseThrow().status()).isEqualTo(ValidationStatus.RUNNING);
    }

    @Test
    void aGroupWithOnlyOneSideCannotBeValidated() {
        // Specification 002 allows registering one side of a group; validating it is refused, because
        // an input without its expected output cannot be verified. All four kinds stay present, so
        // the missing pair is what the rejection is about.
        manifests.liveByDraft.add(artifact(5L, ArtifactKind.SAMPLE_INPUT, 2, 0));

        assertThatThrownBy(this::start).isInstanceOf(DraftValidationException.class)
                .hasMessageContaining("both an input and an expected output");
        assertThat(rounds.rounds).isEmpty();
        assertThat(executor.executions).isEmpty();
    }

    @Test
    void unverifiedHasNoRound() {
        assertThat(service.latest(11L).status()).isEqualTo("UNVERIFIED");
        assertThat(service.latest(11L).roundId()).isNull();
    }

    private StartedValidation start() {
        return service.start(new StartValidationCommand(11L, 3L, "JAVA_21", ENV, ACTOR, "r"));
    }

    private void writeResult(long roundId, String language, String environment, String failure,
                             List<CaseVerdict> verdicts) {
        service.writeResult(new WriteValidationResultCommand(11L, roundId, language, environment,
                failure, verdicts, ACTOR, "r"));
    }

    private static List<CaseVerdict> verdicts(ValidationVerdict verdict) {
        return List.of(new CaseVerdict(1, verdict, null, null),
                new CaseVerdict(2, verdict, null, null),
                new CaseVerdict(3, verdict, null, null),
                new CaseVerdict(4, verdict, null, null));
    }

    private String expectedDigest() {
        return ValidationContentDigest.compute(drafts.content, manifests.artifacts, programs.live,
                "JAVA_21", ENV);
    }

    private static final class DirectUnitOfWork implements ValidationUnitOfWork {
        @Override
        public <T> T execute(Supplier<T> work) {
            return work.get();
        }
    }

    private static final class FixedIdentifiers implements IdentifierGenerator {
        private long next = 100L;

        @Override
        public Number nextId(Object entity) {
            return next++;
        }
    }

    private static final class RecordingExecutor implements ValidationExecutor {
        private final List<ValidationExecution> executions = new ArrayList<>();

        @Override
        public void dispatch(ValidationExecution execution) {
            executions.add(execution);
        }
    }

    /** Mirrors UnavailableValidationExecutor: throws after the round has been committed. */
    private static final class FailingExecutor implements ValidationExecutor {
        private int attempts;

        @Override
        public void dispatch(ValidationExecution execution) {
            attempts++;
            throw new IllegalStateException("No validation executor is configured; round "
                    + execution.roundId() + " remains RUNNING.");
        }
    }

    private static final class RecordingAudit implements ProblemAudit {
        private final List<ProblemAuditEntry> entries = new ArrayList<>();

        @Override
        public void record(ProblemAuditEntry entry) {
            entries.add(entry);
        }
    }

    private static final class FakeDrafts implements ProblemDraftRepository {
        private long revision = 3L;
        private DraftContent content = baseContent();
        private boolean locked;

        @Override
        public java.util.Optional<ProblemDetailRecord> lockDetail(long problemId) {
            locked = true;
            return Optional.of(detail());
        }

        private ProblemDetailRecord detail() {
            ProblemDraft draft = new ProblemDraft(22L, 11L, revision, content, 7L, 7L, NOW, NOW,
                    false);
            return new ProblemDetailRecord(11L, 1000, ProblemStatus.DRAFT, false, 7L, NOW, draft,
                    false);
        }

        @Override public int allocateProblemNo() { throw new UnsupportedOperationException(); }
        @Override public long insertProblem(int problemNo, long createdById) { throw new UnsupportedOperationException(); }
        @Override public long insertDraft(long problemId, DraftContent content, long createdById) { throw new UnsupportedOperationException(); }
        @Override public void attachDraft(long problemId, long draftId) { throw new UnsupportedOperationException(); }
        @Override public java.util.Optional<ProblemDetailRecord> findDetail(long problemId) { return Optional.of(detail()); }
        @Override public boolean updateDraft(long problemId, long draftId, long expectedRevision, DraftContent content, long updatedById) { throw new UnsupportedOperationException(); }
        @Override public boolean advanceRevision(long draftId, long expectedRevision) { throw new UnsupportedOperationException(); }
        @Override public boolean markDeleted(long problemId, long draftId, long updatedById) { throw new UnsupportedOperationException(); }
        @Override public List<com.jack.bytejudge.problem.admin.domain.model.ProblemListItem> findPage(String escapedTitle, Difficulty difficulty, boolean includeDeleted, long offset, int limit) { return List.of(); }
        @Override public long count(String escapedTitle, Difficulty difficulty, boolean includeDeleted) { return 0; }
        @Override public ProblemDraftRepository.LockedDraft lockLiveDraft(long problemId) { throw new UnsupportedOperationException(); }
    }

    private static DraftContent baseContent() {
        return DraftContent.of("Two Sum", "statement", "input", "output", Difficulty.EASY,
                List.of("tag"), 1000, 2000, 256);
    }

    private static final class FakeManifests implements ArtifactManifestRepository {
        private final List<ArtifactManifest> artifacts = new ArrayList<>(List.of(
                artifact(1L, ArtifactKind.SAMPLE_INPUT, 1, 0),
                artifact(2L, ArtifactKind.SAMPLE_OUTPUT, 1, 0),
                artifact(3L, ArtifactKind.HIDDEN_INPUT, 2, 0),
                artifact(4L, ArtifactKind.HIDDEN_OUTPUT, 2, 0)));
        private final List<ArtifactManifest> liveByDraft = new ArrayList<>(artifacts);

        @Override public List<ArtifactManifest> findLiveByDraftId(long draftId) { return liveByDraft; }
        @Override public boolean liveSlotExists(long draftId, ArtifactKind kind, int caseOrder) { return false; }
        @Override public boolean liveGroupExists(long draftId, ArtifactKind kind, int caseOrder) { return false; }
        @Override public int countLiveGroups(long draftId) { return 0; }
        @Override public long insert(com.jack.bytejudge.problem.artifact.domain.model.ProblemArtifact artifact) { throw new UnsupportedOperationException(); }
        @Override public List<ArtifactManifest> findLiveByProblemId(long problemId) { return artifacts; }
        @Override public java.util.Optional<ArtifactManifest> findLiveById(long draftId, long artifactId) { return java.util.Optional.empty(); }
        @Override public boolean updateContent(long draftId, long artifactId, String contentDigest, long byteSize, String fileName) { throw new UnsupportedOperationException(); }
        @Override public boolean deleteLive(long draftId, long artifactId) { throw new UnsupportedOperationException(); }
        @Override public boolean updateDisplayOrder(long draftId, long artifactId, int displayOrder) { throw new UnsupportedOperationException(); }
    }

    private static final class FakePrograms implements DraftProgramRepository {
        private final List<DraftProgram> live = new ArrayList<>(List.of(new DraftProgram(31L, 22L,
                ValidationLanguage.JAVA_21, PROGRAM_DIGEST, 12L, "Validation.java", null)));

        @Override public List<DraftProgram> findByDraftId(long draftId) { return live; }
        @Override public java.util.Optional<DraftProgram> find(long draftId, ValidationLanguage language) { return live.stream().filter(p -> p.language() == language).findFirst(); }
        @Override public long insert(NewProgram program) { throw new UnsupportedOperationException(); }
        @Override public boolean replaceContent(long draftId, ValidationLanguage language, String contentDigest, long byteSize, String fileName, long updatedById) { throw new UnsupportedOperationException(); }
        @Override public boolean delete(long draftId, ValidationLanguage language) { throw new UnsupportedOperationException(); }
    }

    private static ArtifactManifest artifact(long id, ArtifactKind kind, int caseOrder, int displayOrder) {
        return new ArtifactManifest(id, HASH, 4L, "case.txt", kind, caseOrder, displayOrder);
    }

    private static final class FakeRounds implements ValidationRoundRepository {
        private final List<ValidationRound> rounds = new ArrayList<>();
        private final List<NewValidationCaseResult> cases = new ArrayList<>();
        private final List<CaseVerdict> verdicts = new ArrayList<>();
        private final Map<Long, List<ValidationCaseResult>> frozenCases = new HashMap<>();
        private final Map<String, Integer> nextNumbers = new HashMap<>();
        private final Map<Long, List<ValidationRound>> byRoundId = new HashMap<>();

        @Override
        public int nextRoundNo(long draftId, long revision, String digest, String language,
                               String environment) {
            String key = draftId + ":" + revision + ":" + digest + ":" + language + ":" + environment;
            int number = nextNumbers.merge(key, 1, Integer::sum);
            return number;
        }

        @Override
        public long insertRound(NewValidationRound round) {
            ValidationRound stored = new ValidationRound(round.id(), round.problemId(), round.draftId(),
                    round.draftRevision(), round.contentDigest(), round.language(),
                    round.environmentId(), round.roundNo(), round.status(), round.startedAt(), null,
                    null, null, round.operatorId(), NOW, round.operatorId(), NOW);
            rounds.add(stored);
            byRoundId.computeIfAbsent(round.id(), ignored -> new ArrayList<>()).add(stored);
            return round.id();
        }

        @Override
        public void insertCaseResults(long roundId, List<NewValidationCaseResult> newCases) {
            cases.addAll(newCases);
            frozenCases.put(roundId, newCases.stream().map(c -> new ValidationCaseResult(
                    0, roundId, c.caseNo(), c.kind(), c.caseOrder(), c.displayOrder(),
                    c.artifactDigest(), null, null, null)).toList());
        }

        @Override
        public Optional<ValidationRound> lockRound(long problemId, long roundId) {
            return find(roundId);
        }

        @Override
        public Optional<ValidationRound> findLatest(long problemId) {
            return rounds.isEmpty() ? Optional.empty() : Optional.of(rounds.get(rounds.size() - 1));
        }

        @Override
        public Optional<ValidationRound> findRound(long problemId, long roundId) {
            return find(roundId);
        }

        @Override
        public List<ValidationCaseResult> findCaseResults(long roundId) {
            return frozenCases.getOrDefault(roundId, List.of());
        }

        @Override
        public Optional<ValidationRound> findLatestInvalidated(long problemId) {
            return rounds.reversed().stream()
                    .filter(round -> round.status() == ValidationStatus.INVALIDATED).findFirst();
        }

        @Override
        public Optional<ValidationRound> findPassedRound(long problemId, long draftRevision,
                                                         String contentDigest, String language,
                                                         String environmentId) {
            return rounds.reversed().stream()
                    .filter(round -> round.status() == ValidationStatus.PASSED)
                    .filter(round -> round.draftRevision() == draftRevision)
                    .filter(round -> round.contentDigest().equals(contentDigest))
                    .filter(round -> round.language().equals(language))
                    .filter(round -> round.environmentId().equals(environmentId))
                    .findFirst();
        }

        @Override
        public Optional<ValidationRound> findLatestPassedRound(long problemId, long draftRevision) {
            return rounds.reversed().stream()
                    .filter(round -> round.status() == ValidationStatus.PASSED)
                    .filter(round -> round.draftRevision() == draftRevision)
                    .findFirst();
        }

        @Override
        public int invalidateDraft(long problemId, long draftId, Instant at, long operatorId,
                                   String reason) {
            int changed = 0;
            for (int index = 0; index < rounds.size(); index++) {
                ValidationRound current = rounds.get(index);
                if (current.status() == ValidationStatus.INVALIDATED) {
                    continue;
                }
                rounds.set(index, replace(current, ValidationStatus.INVALIDATED, null, reason,
                        at, operatorId));
                changed++;
            }
            return changed;
        }

        @Override
        public boolean finishRound(long roundId, ValidationStatus status, String summary,
                                   String failureReason, Instant at, long operatorId) {
            ValidationRound current = find(roundId).orElseThrow();
            ValidationRound replacement = replace(current, status, summary, failureReason, at,
                    operatorId);
            rounds.set(rounds.indexOf(current), replacement);
            return true;
        }

        @Override
        public void writeCaseVerdicts(long roundId, List<CaseVerdict> newVerdicts) {
            verdicts.addAll(newVerdicts);
        }

        private Optional<ValidationRound> find(long roundId) {
            return rounds.stream().filter(round -> round.id() == roundId).findFirst();
        }

        private static ValidationRound replace(ValidationRound current, ValidationStatus status,
                                               String summary, String reason, Instant at,
                                               long operatorId) {
            return new ValidationRound(current.id(), current.problemId(), current.draftId(),
                    current.draftRevision(), current.contentDigest(), current.language(),
                    current.environmentId(), current.roundNo(), status, current.startedAt(),
                    at, summary, reason, current.createdById(), current.createdAt(), operatorId, at);
        }
    }
}
