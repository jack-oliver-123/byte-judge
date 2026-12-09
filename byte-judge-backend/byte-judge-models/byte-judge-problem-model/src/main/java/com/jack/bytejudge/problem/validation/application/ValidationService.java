package com.jack.bytejudge.problem.validation.application;

import com.jack.bytejudge.problem.admin.application.AdminActor;
import com.jack.bytejudge.problem.admin.domain.DraftValidationException;
import com.jack.bytejudge.problem.admin.domain.model.ProblemDetailRecord;
import com.jack.bytejudge.problem.admin.domain.repository.ProblemDraftRepository;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.artifact.domain.repository.ArtifactManifestRepository;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.validation.application.command.StartValidationCommand;
import com.jack.bytejudge.problem.validation.application.command.WriteValidationResultCommand;
import com.jack.bytejudge.problem.validation.application.port.ValidationExecution;
import com.jack.bytejudge.problem.validation.application.port.ValidationExecutor;
import com.jack.bytejudge.problem.validation.application.port.ValidationResultWriter;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository;
import com.jack.bytejudge.problem.validation.application.port.ValidationUnitOfWork;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.CaseVerdict;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.NewValidationCaseResult;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.NewValidationRound;
import com.jack.bytejudge.problem.validation.application.result.StartedValidation;
import com.jack.bytejudge.problem.validation.application.result.ValidationCaseList;
import com.jack.bytejudge.problem.validation.application.result.ValidationInvalidation;
import com.jack.bytejudge.problem.validation.application.result.ValidationLatest;
import com.jack.bytejudge.problem.validation.application.result.ValidationRoundDetail;
import com.jack.bytejudge.problem.validation.domain.InvalidValidationResultException;
import com.jack.bytejudge.problem.validation.domain.ValidationProgramMissingException;
import com.jack.bytejudge.problem.validation.domain.ValidationRoundNotFoundException;
import com.jack.bytejudge.problem.validation.domain.ValidationVersionConflictException;
import com.jack.bytejudge.problem.validation.domain.model.ValidationCaseResult;
import com.jack.bytejudge.problem.validation.domain.model.ValidationContentDigest;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import com.jack.bytejudge.problem.validation.domain.model.ValidationRound;
import com.jack.bytejudge.problem.validation.domain.model.ValidationStatus;
import com.jack.bytejudge.problem.validation.domain.model.ValidationVerdict;
import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Validation state machine (spec 004 D3). A start locks the draft, freezes the manifest and writes
 * a RUNNING round; the executor is dispatched only after that transaction commits. A write-back
 * trusts only the database-frozen snapshot and never executor-supplied version information.
 */
public final class ValidationService implements ValidationResultWriter {
    /** Fixed marker for an executor that could not be dispatched; no stack trace or endpoint leaks. */
    private static final String EXECUTOR_UNAVAILABLE = "EXECUTOR_UNAVAILABLE";

    private final ProblemDraftRepository drafts;
    private final ArtifactManifestRepository manifests;
    private final DraftProgramRepository programs;
    private final ValidationRoundRepository rounds;
    private final ValidationExecutor executor;
    private final ValidationUnitOfWork unitOfWork;
    private final ProblemAudit audit;
    private final IdentifierGenerator identifiers;
    private final Clock clock;

    public ValidationService(ProblemDraftRepository drafts, ArtifactManifestRepository manifests,
                             DraftProgramRepository programs, ValidationRoundRepository rounds,
                             ValidationExecutor executor, ValidationUnitOfWork unitOfWork,
                             ProblemAudit audit, IdentifierGenerator identifiers) {
        this(drafts, manifests, programs, rounds, executor, unitOfWork, audit, identifiers,
                Clock.systemUTC());
    }

    /** Constructor for deterministic tests; production uses the system UTC clock. */
    public ValidationService(ProblemDraftRepository drafts, ArtifactManifestRepository manifests,
                             DraftProgramRepository programs, ValidationRoundRepository rounds,
                             ValidationExecutor executor, ValidationUnitOfWork unitOfWork,
                             ProblemAudit audit, IdentifierGenerator identifiers, Clock clock) {
        this.drafts = drafts;
        this.manifests = manifests;
        this.programs = programs;
        this.rounds = rounds;
        this.executor = executor;
        this.unitOfWork = unitOfWork;
        this.audit = audit;
        this.identifiers = identifiers;
        this.clock = clock;
    }

    /** Audit the missing-program rejection after the start transaction has rolled back. */
    public StartedValidation start(StartValidationCommand command) {
        try {
            return startOrThrow(command);
        } catch (ValidationProgramMissingException rejected) {
            rejectStartForMissingProgram(command);
            throw rejected;
        }
    }

    private StartedValidation startOrThrow(StartValidationCommand command) {
        // Validation of language happens before any lock so a bad request cannot mutate anything.
        ValidationLanguage language = ValidationLanguage.parse(command.language());
        String environmentId = requireEnvironmentId(command.environmentId());

        // The state-changing work runs in one transaction; dispatch happens strictly after commit.
        var frozen = unitOfWork.execute(() -> {
            ProblemDetailRecord detail = drafts.lockDetail(command.problemId())
                    .orElseThrow(ValidationRoundNotFoundException::new);
            if (detail.deleted()) {
                throw new ValidationRoundNotFoundException();
            }
            // Both reads serve the frozen snapshot and the conflict echo, so the digest the caller
            // receives on a stale revision is computed from exactly the same input.
            List<ArtifactManifest> artifacts = manifests.findLiveByDraftId(detail.draft().id());
            List<DraftProgram> draftPrograms = programs.findByDraftId(detail.draft().id());
            if (detail.draft().revision() != command.expectedRevision()) {
                String digest = ValidationContentDigest.compute(detail.draft().content(), artifacts,
                        draftPrograms, language.name(), environmentId);
                throw new ValidationVersionConflictException(detail.draft().revision(), digest);
            }
            requireProgram(draftPrograms, language);
            requireCompleteTestData(artifacts);
            String digest = ValidationContentDigest.compute(detail.draft().content(), artifacts,
                    draftPrograms, language.name(), environmentId);
            Instant now = clock.instant();
            int roundNo = rounds.nextRoundNo(detail.draft().id(), detail.draft().revision(), digest,
                    language.name(), environmentId);
            long roundId = identifiers.nextId(command.problemId()).longValue();
            rounds.insertRound(new NewValidationRound(roundId, command.problemId(),
                    detail.draft().id(), detail.draft().revision(), digest, language.name(),
                    environmentId, roundNo, ValidationStatus.RUNNING, now,
                    command.actor().userId()));
            // One computation feeds both the stored rows and the executor snapshot, so the case
            // numbers the executor reports cannot drift from the numbers that were frozen.
            List<ValidationExecution.FrozenCase> cases = frozenCases(artifacts);
            rounds.insertCaseResults(roundId, cases.stream()
                    .map(frozenCase -> new NewValidationCaseResult(0, frozenCase.caseNo(),
                            frozenCase.kind(), frozenCase.caseOrder(), frozenCase.displayOrder(),
                            frozenCase.artifactDigest()))
                    .toList());
            audit.record(ProblemAuditEntry.validationStarted(command.actor().userId(),
                    command.actor().account(), command.problemId(), command.requestId()));
            return new Frozen(roundId, detail.draft().id(), detail.draft().revision(), digest,
                    detail.draft().content(), artifacts, draftPrograms, cases);
        });

        ValidationStatus status = ValidationStatus.RUNNING;
        try {
            executor.dispatch(new ValidationExecution(frozen.roundId(), command.problemId(),
                    frozen.draftId(), frozen.revision(), frozen.digest(), language.name(),
                    environmentId, frozen.content(), frozen.artifacts(), frozen.programs(),
                    frozen.cases(), command.actor(), command.requestId()));
        } catch (RuntimeException dispatchFailure) {
            // The round is already committed as RUNNING. Without a terminal write-back it would
            // never finish (spec 004 acceptance 4); finish it here. No exception escapes to HTTP.
            status = failDispatch(command, frozen.roundId());
        }
        return new StartedValidation(frozen.roundId(), frozen.revision(), frozen.digest(),
                language.name(), environmentId, status);
    }

    /** Marks a committed RUNNING round FAILED after a dispatch error, in a fresh transaction. */
    private ValidationStatus failDispatch(StartValidationCommand command, long roundId) {
        return unitOfWork.execute(() -> {
            // finishRound only updates rows still RUNNING: if the executor wrote back before
            // throwing, its terminal result stands and must not be overwritten or re-audited.
            boolean finished = rounds.finishRound(roundId, ValidationStatus.FAILED,
                    "EXECUTION_FAILED", EXECUTOR_UNAVAILABLE, clock.instant(),
                    command.actor().userId());
            if (finished) {
                audit.record(ProblemAuditEntry.validationFailed(command.actor().userId(),
                        command.actor().account(), EXECUTOR_UNAVAILABLE, command.problemId(),
                        command.requestId()));
                return ValidationStatus.FAILED;
            }
            return rounds.findRound(command.problemId(), roundId)
                    .map(ValidationRound::status)
                    .orElse(ValidationStatus.FAILED);
        });
    }

    private void rejectStartForMissingProgram(StartValidationCommand command) {
        try {
            audit.record(ProblemAuditEntry.validationStartRejected(command.actor().userId(),
                    command.actor().account(), "PROGRAM_MISSING", command.problemId(),
                    command.requestId()));
        } catch (RuntimeException ignored) {
            // The primary outcome is already determined; leave it untouched.
        }
    }

    public void writeResult(WriteValidationResultCommand command) {
        unitOfWork.execute(() -> {
            ProblemDetailRecord detail = drafts.lockDetail(command.problemId())
                    .orElseThrow(ValidationRoundNotFoundException::new);
            if (detail.deleted()) {
                throw new ValidationRoundNotFoundException();
            }
            ValidationRound round = rounds.lockRound(command.problemId(), command.roundId())
                    .orElseThrow(ValidationRoundNotFoundException::new);
            if (round.status() == ValidationStatus.INVALIDATED) {
                return null;
            }
            if (round.status() != ValidationStatus.RUNNING) {
                throw new DraftValidationException("Validation round is already finished.");
            }
            Instant now = clock.instant();
            boolean matches = round.draftRevision() == detail.draft().revision()
                    && command.language().equals(round.language())
                    && command.environmentId().equals(round.environmentId())
                    && round.contentDigest().equals(ValidationContentDigest.compute(
                            detail.draft().content(), manifests.findLiveByDraftId(detail.draft().id()),
                            programs.findByDraftId(detail.draft().id()), round.language(),
                            round.environmentId()));
            if (!matches) {
                rejectResult(round, detail, command, now);
                return null;
            }
            List<ValidationCaseResult> frozen = rounds.findCaseResults(round.id());
            List<CaseVerdict> verdicts = requireAccountedVerdicts(frozen, command.cases(),
                    command.executionFailureReason());
            // PASSED means every frozen test point ran and every one of them was AC; a partial
            // result that happens to be all AC does not make the round pass.
            boolean allAc = command.executionFailureReason() == null
                    && !verdicts.isEmpty()
                    && verdicts.size() == frozen.size()
                    && verdicts.stream().allMatch(v -> v.verdict() == ValidationVerdict.AC);
            ValidationStatus status = allAc ? ValidationStatus.PASSED : ValidationStatus.FAILED;
            String reason = allAc ? null : resultReason(command.executionFailureReason(), verdicts);
            rounds.finishRound(round.id(), status, allAc ? "ALL_AC" : "NOT_ALL_AC", reason,
                    now, command.actor().userId());
            rounds.writeCaseVerdicts(round.id(), verdicts);
            if (allAc) {
                audit.record(ProblemAuditEntry.validationPassed(command.actor().userId(),
                        command.actor().account(), command.problemId(), command.requestId()));
            } else {
                audit.record(ProblemAuditEntry.validationFailed(command.actor().userId(),
                        command.actor().account(), reason, command.problemId(), command.requestId()));
            }
            return null;
        });
    }

    /** The three-way comparison failed: the result is void, never promoted to PASSED/FAILED. */
    private void rejectResult(ValidationRound round, ProblemDetailRecord detail,
                              WriteValidationResultCommand command, Instant now) {
        rounds.finishRound(round.id(), ValidationStatus.INVALIDATED, null, "STALE", now,
                command.actor().userId());
        adminOrSystemAudit(command.actor(), detail, command, "RESULT_STALE");
    }

    private void adminOrSystemAudit(AdminActor actor, ProblemDetailRecord detail,
                                    WriteValidationResultCommand command, String reason) {
        audit.record(ProblemAuditEntry.validationResultRejected(actor.userId(), actor.account(),
                reason, detail.problemId(), command.requestId()));
    }

    public ValidationLatest latest(long problemId) {
        return rounds.findLatest(problemId)
                .map(round -> new ValidationLatest(problemId, round.status().name(), round.id(),
                        round.draftRevision(), round.contentDigest(), round.language(),
                        round.environmentId(), round.roundNo(), round.startedAt(), round.finishedAt(),
                        round.resultSummary(), round.failureReason()))
                .orElseGet(() -> ValidationLatest.unverified(problemId));
    }

    public ValidationRoundDetail round(long problemId, long roundId) {
        return new ValidationRoundDetail(rounds.findRound(problemId, roundId)
                .orElseThrow(ValidationRoundNotFoundException::new));
    }

    public ValidationCaseList cases(long problemId, long roundId) {
        rounds.findRound(problemId, roundId).orElseThrow(ValidationRoundNotFoundException::new);
        return new ValidationCaseList(rounds.findCaseResults(roundId));
    }

    public ValidationInvalidation invalidation(long problemId) {
        return rounds.findLatestInvalidated(problemId)
                .map(round -> new ValidationInvalidation(true, round.id(), round.failureReason(),
                        round.updatedAt()))
                .orElseGet(() -> new ValidationInvalidation(false, null, null, null));
    }

    private static String requireEnvironmentId(String environmentId) {
        if (environmentId == null || environmentId.isBlank() || environmentId.length() > 64) {
            throw new DraftValidationException("A valid environmentId is required.");
        }
        return environmentId;
    }

    /**
     * FR-12: the program is what verifies the test points, so a language without one cannot be
     * validated. Rejecting before the round is written keeps the draft out of a RUNNING state that
     * nothing could ever finish.
     */
    private static void requireProgram(List<DraftProgram> draftPrograms, ValidationLanguage language) {
        boolean present = draftPrograms.stream()
                .anyMatch(program -> program.language() == language);
        if (!present) {
            throw new ValidationProgramMissingException(language.name());
        }
    }

    /**
     * A validation needs at least one sample group and one hidden group, and every group it does
     * have must be complete: an input without its expected output cannot verify anything, and
     * rejecting it before the round exists keeps the draft out of a RUNNING state that could never
     * reach a verdict. Uploading one side of a group stays allowed (specification 002); validating it
     * does not.
     */
    private static void requireCompleteTestData(List<ArtifactManifest> artifacts) {
        boolean sampleInput = artifacts.stream().anyMatch(a -> a.kind() == ArtifactKind.SAMPLE_INPUT);
        boolean sampleOutput = artifacts.stream().anyMatch(a -> a.kind() == ArtifactKind.SAMPLE_OUTPUT);
        boolean hiddenInput = artifacts.stream().anyMatch(a -> a.kind() == ArtifactKind.HIDDEN_INPUT);
        boolean hiddenOutput = artifacts.stream().anyMatch(a -> a.kind() == ArtifactKind.HIDDEN_OUTPUT);
        if (!(sampleInput && sampleOutput && hiddenInput && hiddenOutput)) {
            throw new DraftValidationException("Sample and hidden test data are both required.");
        }
        java.util.Set<String> inputs = groupKeys(artifacts, true);
        java.util.Set<String> outputs = groupKeys(artifacts, false);
        if (!inputs.equals(outputs)) {
            throw new DraftValidationException(
                    "Every test-data group needs both an input and an expected output.");
        }
    }

    /** {@code family:caseOrder} of the input (or expected-output) files present in the draft. */
    private static java.util.Set<String> groupKeys(List<ArtifactManifest> artifacts, boolean inputs) {
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (ArtifactManifest artifact : artifacts) {
            boolean input = artifact.kind() == ArtifactKind.SAMPLE_INPUT
                    || artifact.kind() == ArtifactKind.HIDDEN_INPUT;
            if (input == inputs) {
                keys.add(artifact.kind().family().name() + ":" + artifact.caseOrder());
            }
        }
        return keys;
    }

    private static List<ValidationExecution.FrozenCase> frozenCases(List<ArtifactManifest> artifacts) {
        List<ArtifactManifest> sorted = new ArrayList<>(artifacts);
        sorted.sort(java.util.Comparator.comparing((ArtifactManifest a) -> a.kind().name())
                .thenComparingInt(ArtifactManifest::caseOrder)
                .thenComparingInt(ArtifactManifest::displayOrder)
                .thenComparingLong(ArtifactManifest::id));
        List<ValidationExecution.FrozenCase> cases = new ArrayList<>(sorted.size());
        for (int index = 0; index < sorted.size(); index++) {
            ArtifactManifest artifact = sorted.get(index);
            cases.add(new ValidationExecution.FrozenCase(index + 1, artifact.kind(),
                    artifact.caseOrder(), artifact.displayOrder(), artifact.contentDigest()));
        }
        return cases;
    }

    /**
     * Checks the shape of a write-back against the frozen case rows.
     *
     * <p>BR-04 stops at the first non-AC test point and does not record the rest as passed or failed,
     * so a result may report only the cases that actually ran: the reported numbers must be a subset
     * of the frozen ones, with no duplicates, no unknown numbers and no {@code null} verdict. A result
     * that reports nothing at all is only acceptable together with a round-level failure reason
     * (a compile failure or a platform error before the first point), because otherwise the round
     * would finish without any record of what happened.
     */
    private List<CaseVerdict> requireAccountedVerdicts(List<ValidationCaseResult> frozen,
                                                       List<CaseVerdict> submitted,
                                                       String executionFailureReason) {
        List<CaseVerdict> verdicts = submitted == null ? List.of() : submitted;
        if (verdicts.isEmpty()) {
            if (executionFailureReason == null) {
                throw new InvalidValidationResultException(
                        "A result without verdicts needs an execution failure reason.");
            }
            return verdicts;
        }
        if (verdicts.stream().anyMatch(verdict -> verdict.verdict() == null)) {
            throw new InvalidValidationResultException("Every reported case needs a valid verdict.");
        }
        java.util.Set<Integer> frozenNumbers = new java.util.HashSet<>();
        for (ValidationCaseResult caseResult : frozen) {
            frozenNumbers.add(caseResult.caseNo());
        }
        java.util.Set<Integer> reported = new java.util.HashSet<>();
        for (CaseVerdict verdict : verdicts) {
            if (!frozenNumbers.contains(verdict.caseNo())) {
                throw new InvalidValidationResultException(
                        "Verdict case numbers do not match the frozen cases.");
            }
            if (!reported.add(verdict.caseNo())) {
                throw new InvalidValidationResultException("A verdict case number is reported twice.");
            }
        }
        return verdicts;
    }

    private static String resultReason(String executionFailureReason, List<CaseVerdict> verdicts) {
        if (executionFailureReason != null) {
            return shorten(executionFailureReason);
        }
        return verdicts.stream()
                .filter(v -> v.verdict() != ValidationVerdict.AC)
                .map(v -> String.valueOf(v.verdict()))
                .findFirst()
                .orElse("NOT_ALL_AC");
    }

    private static String shorten(String value) {
        return value.length() <= 256 ? value : value.substring(0, 256);
    }

    private record Frozen(long roundId, long draftId, long revision, String digest,
                          com.jack.bytejudge.problem.admin.domain.model.DraftContent content,
                          List<ArtifactManifest> artifacts, List<DraftProgram> programs,
                          List<ValidationExecution.FrozenCase> cases) {}
}
