package com.jack.bytejudge.problem.validation.application.port;

import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.validation.domain.model.ValidationCaseResult;
import com.jack.bytejudge.problem.validation.domain.model.ValidationRound;
import com.jack.bytejudge.problem.validation.domain.model.ValidationStatus;
import com.jack.bytejudge.problem.validation.domain.model.ValidationVerdict;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence port for validation rounds and their frozen case rows. */
public interface ValidationRoundRepository {

    int nextRoundNo(long draftId, long draftRevision, String contentDigest, String language,
                    String environmentId);

    long insertRound(NewValidationRound round);

    void insertCaseResults(long roundId, List<NewValidationCaseResult> cases);

    /** Locks the round row; callers lock the draft first to keep a single lock order. */
    Optional<ValidationRound> lockRound(long problemId, long roundId);

    Optional<ValidationRound> findLatest(long problemId);

    Optional<ValidationRound> findRound(long problemId, long roundId);

    List<ValidationCaseResult> findCaseResults(long roundId);

    Optional<ValidationRound> findLatestInvalidated(long problemId);

    /**
     * The newest round that proved exactly this frozen input, used by the publish gate (spec 004
     * D5). All four facts must match: a round that passed on another revision, another digest or
     * another language/environment proves nothing about the draft being published.
     */
    Optional<ValidationRound> findPassedRound(long problemId, long draftRevision,
                                              String contentDigest, String language,
                                              String environmentId);

    /**
     * The newest PASSED round for one draft revision, whatever its digest or environment. It never
     * satisfies the gate by itself; it lets the refusal say which of the three comparisons failed
     * instead of collapsing every case into "not verified".
     */
    Optional<ValidationRound> findLatestPassedRound(long problemId, long draftRevision);

    /** Marks RUNNING/PASSED/FAILED rows INVALIDATED; returns the number changed. */
    int invalidateDraft(long problemId, long draftId, Instant at, long operatorId, String reason);

    boolean finishRound(long roundId, ValidationStatus status, String resultSummary,
                        String failureReason, Instant at, long operatorId);

    void writeCaseVerdicts(long roundId, List<CaseVerdict> verdicts);

    record NewValidationRound(long id, long problemId, long draftId, long draftRevision,
                              String contentDigest, String language, String environmentId,
                              int roundNo, ValidationStatus status, Instant startedAt,
                              long operatorId) {}

    record NewValidationCaseResult(long id, int caseNo, ArtifactKind kind, int caseOrder,
                                   int displayOrder, String artifactDigest) {}

    record CaseVerdict(int caseNo, ValidationVerdict verdict, String evidenceSummary,
                       String failureReason) {}
}
