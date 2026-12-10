package com.jack.bytejudge.problem.validation.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository;
import com.jack.bytejudge.problem.validation.domain.model.ValidationCaseResult;
import com.jack.bytejudge.problem.validation.domain.model.ValidationRound;
import com.jack.bytejudge.problem.validation.domain.model.ValidationStatus;
import com.jack.bytejudge.problem.validation.domain.model.ValidationVerdict;
import com.jack.bytejudge.problem.validation.infrastructure.persistence.entity.ValidationCaseResultRow;
import com.jack.bytejudge.problem.validation.infrastructure.persistence.entity.ValidationRoundRow;
import com.jack.bytejudge.problem.validation.infrastructure.persistence.mapper.ProblemValidationCaseResultMapper;
import com.jack.bytejudge.problem.validation.infrastructure.persistence.mapper.ProblemValidationRoundMapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** MyBatis adapter for validation rounds and their frozen case results. */
public final class MybatisValidationRoundRepository implements ValidationRoundRepository {
    private final ProblemValidationRoundMapper rounds;
    private final ProblemValidationCaseResultMapper cases;
    private final IdentifierGenerator identifiers;

    public MybatisValidationRoundRepository(ProblemValidationRoundMapper rounds,
                                            ProblemValidationCaseResultMapper cases,
                                            IdentifierGenerator identifiers) {
        this.rounds = rounds;
        this.cases = cases;
        this.identifiers = identifiers;
    }

    @Override
    public int nextRoundNo(long draftId, long draftRevision, String contentDigest, String language,
                           String environmentId) {
        return rounds.nextRoundNo(draftId, draftRevision, contentDigest, language, environmentId);
    }

    @Override
    public long insertRound(NewValidationRound round) {
        rounds.insertRound(round.id(), round.problemId(), round.draftId(), round.draftRevision(),
                round.contentDigest(), round.language(), round.environmentId(), round.roundNo(),
                round.status().name(), local(round.startedAt()), round.operatorId());
        return round.id();
    }

    @Override
    public void insertCaseResults(long roundId, List<NewValidationCaseResult> rows) {
        for (NewValidationCaseResult row : rows) {
            long id = identifiers.nextId(row).longValue();
            cases.insert(id, roundId, row.caseNo(), row.kind().name(), row.caseOrder(),
                    row.displayOrder(), row.artifactDigest());
        }
    }

    @Override
    public Optional<ValidationRound> lockRound(long problemId, long roundId) {
        return Optional.ofNullable(rounds.lockRound(problemId, roundId)).map(this::toRound);
    }

    @Override
    public Optional<ValidationRound> findLatest(long problemId) {
        return Optional.ofNullable(rounds.findLatest(problemId)).map(this::toRound);
    }

    @Override
    public Optional<ValidationRound> findRound(long problemId, long roundId) {
        return Optional.ofNullable(rounds.findRound(problemId, roundId)).map(this::toRound);
    }

    @Override
    public List<ValidationCaseResult> findCaseResults(long roundId) {
        return cases.findByRoundId(roundId).stream().map(this::toCase).toList();
    }

    @Override
    public Optional<ValidationRound> findLatestInvalidated(long problemId) {
        return Optional.ofNullable(rounds.findLatestInvalidated(problemId)).map(this::toRound);
    }

    @Override
    public Optional<ValidationRound> findPassedRound(long problemId, long draftRevision,
                                                     String contentDigest, String language,
                                                     String environmentId) {
        return Optional.ofNullable(rounds.findPassedRound(problemId, draftRevision, contentDigest,
                language, environmentId)).map(this::toRound);
    }

    @Override
    public Optional<ValidationRound> findLatestPassedRound(long problemId, long draftRevision) {
        return Optional.ofNullable(rounds.findLatestPassedRound(problemId, draftRevision))
                .map(this::toRound);
    }

    @Override
    public int invalidateDraft(long problemId, long draftId, Instant at, long operatorId,
                               String reason) {
        return rounds.invalidateDraft(problemId, draftId, local(at), operatorId, reason);
    }

    @Override
    public boolean finishRound(long roundId, ValidationStatus status, String resultSummary,
                               String failureReason, Instant at, long operatorId) {
        return rounds.finishRound(roundId, status.name(), resultSummary, failureReason, local(at),
                operatorId) == 1;
    }

    @Override
    public void writeCaseVerdicts(long roundId, List<CaseVerdict> verdicts) {
        for (CaseVerdict verdict : verdicts) {
            cases.updateVerdict(roundId, verdict.caseNo(), verdict.verdict().name(),
                    verdict.evidenceSummary(), verdict.failureReason());
        }
    }

    private static LocalDateTime local(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private ValidationRound toRound(ValidationRoundRow row) {
        return new ValidationRound(row.id(), row.problemId(), row.draftId(), row.draftRevision(),
                row.contentDigest(), row.language(), row.environmentId(), row.roundNo(),
                ValidationStatus.valueOf(row.status()), instant(row.startedAt()),
                instant(row.finishedAt()), row.resultSummary(), row.failureReason(),
                row.createdById(), instant(row.createdAt()), row.updatedById(), instant(row.updatedAt()));
    }

    private ValidationCaseResult toCase(ValidationCaseResultRow row) {
        return new ValidationCaseResult(row.id(), row.roundId(), row.caseNo(),
                ArtifactKind.valueOf(row.kind()), row.caseOrder(), row.displayOrder(),
                row.artifactDigest(), row.verdict() == null ? null : ValidationVerdict.valueOf(row.verdict()),
                row.evidenceSummary(), row.failureReason());
    }
}
