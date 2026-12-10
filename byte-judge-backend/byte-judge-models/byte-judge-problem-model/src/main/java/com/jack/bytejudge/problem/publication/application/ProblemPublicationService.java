package com.jack.bytejudge.problem.publication.application;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.problem.admin.domain.DraftValidationException;
import com.jack.bytejudge.problem.admin.domain.ProblemNotFoundException;
import com.jack.bytejudge.problem.admin.domain.model.ProblemDetailRecord;
import com.jack.bytejudge.problem.admin.domain.model.ProblemStatus;
import com.jack.bytejudge.problem.admin.domain.repository.ProblemDraftRepository;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.artifact.domain.repository.ArtifactManifestRepository;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.publication.application.command.PublishProblemCommand;
import com.jack.bytejudge.problem.publication.application.command.WithdrawProblemCommand;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository.NewProblemVersion;
import com.jack.bytejudge.problem.publication.application.port.PublicationUnitOfWork;
import com.jack.bytejudge.problem.publication.application.result.PublicationState;
import com.jack.bytejudge.problem.publication.domain.ProblemNotWithdrawableException;
import com.jack.bytejudge.problem.publication.domain.PublicationGateReason;
import com.jack.bytejudge.problem.publication.domain.PublishGateException;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersionStatus;
import com.jack.bytejudge.problem.publication.domain.model.SnapshotState;
import com.jack.bytejudge.problem.publication.domain.model.VersionSnapshot;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository;
import com.jack.bytejudge.problem.validation.domain.model.ValidationContentDigest;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import com.jack.bytejudge.problem.validation.domain.model.ValidationRound;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Publication use cases (FR-11, spec 004 D5).
 *
 * <p>The publish gate is one transaction that locks the problem and draft, recomputes the frozen
 * fingerprint from the live rows and then requires a PASSED round whose revision, fingerprint,
 * language and environment all still match. Anything else is refused with {@code 40910} plus the
 * failing clause, never with a partial version.
 *
 * <p>Rejections are audited <em>after</em> the transaction has rolled back: the refusal is a fact
 * about the request, and an audit insert inside the same transaction would be rolled back with it.
 * This mirrors the missing-program rejection in {@code ValidationService}.
 */
public final class ProblemPublicationService {
    private final ProblemDraftRepository drafts;
    private final ArtifactManifestRepository manifests;
    private final DraftProgramRepository programs;
    private final ValidationRoundRepository rounds;
    private final ProblemVersionRepository versions;
    private final ProblemAudit audit;
    private final PublicationUnitOfWork unitOfWork;
    private final IdentifierGenerator identifiers;
    private final Clock clock;
    /**
     * Builds the frozen content written alongside the version row. A seam keeps the publish path
     * testable without the volume and lets the snapshot logic live in one place.
     */
    private final VersionSnapshotBuilder snapshotBuilder;

    /** Builds the snapshot written by a successful publish. */
    @FunctionalInterface
    public interface VersionSnapshotBuilder {
        VersionSnapshot build(long versionId, ProblemDetailRecord detail,
                              List<ArtifactManifest> artifacts, List<DraftProgram> programs,
                              String language, String environmentId, String contentDigest);
    }

    public ProblemPublicationService(ProblemDraftRepository drafts,
                                     ArtifactManifestRepository manifests,
                                     DraftProgramRepository programs,
                                     ValidationRoundRepository rounds,
                                     ProblemVersionRepository versions, ProblemAudit audit,
                                     PublicationUnitOfWork unitOfWork,
                                     IdentifierGenerator identifiers) {
        this(drafts, manifests, programs, rounds, versions, audit, unitOfWork, identifiers,
                Clock.systemUTC(), defaultSnapshotBuilder());
    }

    /** Constructor for deterministic tests; production uses the system UTC clock. */
    public ProblemPublicationService(ProblemDraftRepository drafts,
                                     ArtifactManifestRepository manifests,
                                     DraftProgramRepository programs,
                                     ValidationRoundRepository rounds,
                                     ProblemVersionRepository versions, ProblemAudit audit,
                                     PublicationUnitOfWork unitOfWork,
                                     IdentifierGenerator identifiers, Clock clock) {
        this(drafts, manifests, programs, rounds, versions, audit, unitOfWork, identifiers, clock,
                defaultSnapshotBuilder());
    }

    /** Full constructor, used to inject the snapshot builder explicitly. */
    public ProblemPublicationService(ProblemDraftRepository drafts,
                                     ArtifactManifestRepository manifests,
                                     DraftProgramRepository programs,
                                     ValidationRoundRepository rounds,
                                     ProblemVersionRepository versions, ProblemAudit audit,
                                     PublicationUnitOfWork unitOfWork,
                                     IdentifierGenerator identifiers, Clock clock,
                                     VersionSnapshotBuilder snapshotBuilder) {
        this.drafts = drafts;
        this.manifests = manifests;
        this.programs = programs;
        this.rounds = rounds;
        this.versions = versions;
        this.audit = audit;
        this.unitOfWork = unitOfWork;
        this.identifiers = identifiers;
        this.clock = clock;
        this.snapshotBuilder = snapshotBuilder;
    }

    /**
     * The production builder. It is the same pure conversion
     * {@link ProblemVersionSnapshotService#build} performs, factored onto the snapshot type so the
     * publish path needs no volume and there is only one definition of what a snapshot contains.
     */
    private static VersionSnapshotBuilder defaultSnapshotBuilder() {
        return VersionSnapshot::capture;
    }

    /** Publishes the current draft, or answers idempotently when the same version is already served. */
    public PublicationState publish(PublishProblemCommand command) {
        try {
            return unitOfWork.execute(() -> publishOrThrow(command));
        } catch (PublishGateException rejected) {
            rejectPublish(command, rejected);
            throw rejected;
        }
    }

    private PublicationState publishOrThrow(PublishProblemCommand command) {
        // Language and environment are validated before any lock so a bad request changes nothing.
        ValidationLanguage language = ValidationLanguage.parse(command.language());
        String environmentId = requireEnvironmentId(command.environmentId());

        ProblemDetailRecord detail = requireLive(command.problemId());
        List<ArtifactManifest> artifacts = manifests.findLiveByDraftId(detail.draft().id());
        List<DraftProgram> draftPrograms = programs.findByDraftId(detail.draft().id());
        // Recomputing the fingerprint from the live rows is the second lock: a stored proof is only
        // usable when it describes exactly these bytes, this program, this language, this sandbox.
        String digest = ValidationContentDigest.compute(detail.draft().content(), artifacts,
                draftPrograms, language.name(), environmentId);

        if (detail.status() == ProblemStatus.PUBLISHED) {
            return repeatOrRefuse(command, detail, language, environmentId, digest);
        }
        if (detail.draft().revision() != command.expectedRevision()) {
            throw new PublishGateException(PublicationGateReason.REVISION_CHANGED,
                    detail.draft().revision(), digest);
        }
        long revision = detail.draft().revision();
        ValidationRound proof = rounds.findPassedRound(command.problemId(), revision, digest,
                        language.name(), environmentId)
                .orElseThrow(() -> new PublishGateException(
                        refusalReason(command.problemId(), revision, digest, language, environmentId),
                        revision, digest));

        Instant now = clock.instant();
        int versionNo = versions.nextVersionNo(command.problemId());
        long versionId = identifiers.nextId(command).longValue();
        versions.insert(new NewProblemVersion(versionId, command.problemId(), versionNo,
                detail.draft().id(), revision, digest, language.name(), environmentId, proof.id(),
                command.actor().userId(), now));
        // The snapshot is written in the same transaction, from the very rows the fingerprint was
        // computed from, so the version row and the content it freezes become visible together.
        // Without it the version row survives the next draft edit but the content does not, which
        // is exactly the FR-11 gap V9 closes.
        versions.insertSnapshot(snapshotBuilder.build(versionId, detail, artifacts, draftPrograms,
                language.name(), environmentId, digest));
        if (!versions.attachPublishedVersion(command.problemId(), versionId, now)) {
            // The row lock makes this unreachable in practice; refusing beats publishing twice.
            throw new PublishGateException(PublicationGateReason.ALREADY_PUBLISHED, revision, digest);
        }
        audit.record(ProblemAuditEntry.problemPublished(command.actor().userId(),
                command.actor().account(), "V" + versionNo, command.problemId(), command.requestId()));
        return new PublicationState(command.problemId(), detail.problemNo(), ProblemStatus.PUBLISHED,
                new ProblemVersion(versionId, command.problemId(), versionNo, detail.draft().id(),
                        revision, digest, language.name(), environmentId, proof.id(),
                        SnapshotState.CAPTURED,
                        ProblemVersionStatus.PUBLISHED, command.actor().userId(), now, null, null),
                false);
    }

    /**
     * A repeated publish of the same, unchanged content is an idempotent success: the served
     * version is returned and no second version row or audit fact is created. Any other state of a
     * published problem is a conflict, because the administrator's copy no longer matches what is
     * being served.
     */
    private PublicationState repeatOrRefuse(PublishProblemCommand command, ProblemDetailRecord detail,
                                            ValidationLanguage language, String environmentId,
                                            String digest) {
        long revision = detail.draft().revision();
        ProblemVersion served = versions.findCurrent(command.problemId())
                .filter(ProblemVersion::isServed)
                .orElseThrow(() -> new PublishGateException(
                        PublicationGateReason.ALREADY_PUBLISHED, revision, digest));
        boolean sameContent = served.draftRevision() == revision
                && served.contentDigest().equals(digest)
                && served.language().equals(language.name())
                && served.environmentId().equals(environmentId);
        if (!sameContent) {
            throw new PublishGateException(PublicationGateReason.ALREADY_PUBLISHED, revision, digest);
        }
        return new PublicationState(command.problemId(), detail.problemNo(), detail.status(), served,
                true);
    }

    /**
     * Why the exact proof is missing. The environment pair is compared first on purpose: the
     * fingerprint already covers language and environment, so a pass under another sandbox always
     * also has another fingerprint. Reporting {@code ENVIRONMENT_MISMATCH} there is the actionable
     * answer ("re-validate in the environment you are publishing to"); the fingerprint difference
     * alone would read as "your content changed", which it did not.
     */
    private PublicationGateReason refusalReason(long problemId, long revision, String digest,
                                                ValidationLanguage language, String environmentId) {
        return rounds.findLatestPassedRound(problemId, revision)
                .map(passed -> {
                    boolean sameEnvironment = passed.language().equals(language.name())
                            && passed.environmentId().equals(environmentId);
                    if (!sameEnvironment) {
                        return PublicationGateReason.ENVIRONMENT_MISMATCH;
                    }
                    return passed.contentDigest().equals(digest)
                            ? PublicationGateReason.VALIDATION_NOT_PASSED
                            : PublicationGateReason.CONTENT_CHANGED;
                })
                .orElse(PublicationGateReason.VALIDATION_NOT_PASSED);
    }

    /** Withdraws the served version; the version row and its history are kept (FR-11 / BR-08). */
    public PublicationState withdraw(WithdrawProblemCommand command) {
        try {
            return unitOfWork.execute(() -> withdrawOrThrow(command));
        } catch (ProblemNotWithdrawableException rejected) {
            rejectWithdraw(command, "NOT_PUBLISHED");
            throw rejected;
        } catch (PublishGateException rejected) {
            rejectWithdraw(command, rejected.reason().name());
            throw rejected;
        }
    }

    private PublicationState withdrawOrThrow(WithdrawProblemCommand command) {
        ProblemDetailRecord detail = requireLive(command.problemId());
        if (detail.status() != ProblemStatus.PUBLISHED) {
            return repeatWithdrawal(command, detail);
        }
        ProblemVersion served = versions.findCurrent(command.problemId())
                .filter(ProblemVersion::isServed)
                .orElseThrow(ProblemNotFoundException::new);
        String digest = served.contentDigest();
        if (detail.draft().revision() != command.expectedRevision()) {
            throw new PublishGateException(PublicationGateReason.REVISION_CHANGED,
                    detail.draft().revision(), digest);
        }
        Instant now = clock.instant();
        long operatorId = command.actor().userId();
        if (!versions.markWithdrawn(served.id(), operatorId, now)
                || !versions.detachPublishedVersion(command.problemId(), served.id(), now)) {
            throw new PublishGateException(PublicationGateReason.ALREADY_PUBLISHED,
                    detail.draft().revision(), digest);
        }
        audit.record(ProblemAuditEntry.problemWithdrawn(operatorId, command.actor().account(),
                command.problemId(), command.requestId()));
        return new PublicationState(command.problemId(), detail.problemNo(), ProblemStatus.DRAFT,
                new ProblemVersion(served.id(), served.problemId(), served.versionNo(),
                        served.draftId(), served.draftRevision(), served.contentDigest(),
                        served.language(), served.environmentId(), served.validationRoundId(),
                        served.snapshotState(),
                        ProblemVersionStatus.WITHDRAWN, served.publishedById(), served.publishedAt(),
                        operatorId, now),
                false);
    }

    /**
     * Nothing is being served. Repeating the withdrawal that was already accepted for the same
     * revision is an idempotent success; anything else has nothing to withdraw.
     */
    private PublicationState repeatWithdrawal(WithdrawProblemCommand command,
                                              ProblemDetailRecord detail) {
        if (detail.status() != ProblemStatus.DRAFT || !detail.everPublished()) {
            throw new ProblemNotWithdrawableException();
        }
        ProblemVersion withdrawn = versions.findLatestWithdrawn(command.problemId())
                .orElseThrow(ProblemNotWithdrawableException::new);
        if (detail.draft().revision() != command.expectedRevision()) {
            throw new ProblemNotWithdrawableException();
        }
        return new PublicationState(command.problemId(), detail.problemNo(), detail.status(),
                withdrawn, true);
    }

    /** Read-only publication state; the B-side editor reads this to show the served version. */
    public PublicationState current(long problemId) {
        ProblemDetailRecord detail = drafts.findDetail(problemId)
                .orElseThrow(ProblemNotFoundException::new);
        if (detail.deleted()) {
            throw new ProblemNotFoundException();
        }
        return versions.findCurrent(problemId)
                .map(version -> new PublicationState(problemId, detail.problemNo(), detail.status(),
                        version, false))
                .orElseGet(() -> PublicationState.unpublished(problemId, detail.problemNo(),
                        detail.status()));
    }

    private ProblemDetailRecord requireLive(long problemId) {
        ProblemDetailRecord detail = drafts.lockDetail(problemId)
                .orElseThrow(ProblemNotFoundException::new);
        if (detail.deleted() || detail.status() == ProblemStatus.DELETED) {
            throw new ProblemNotFoundException();
        }
        return detail;
    }

    private static String requireEnvironmentId(String environmentId) {
        if (environmentId == null || environmentId.isBlank() || environmentId.length() > 64) {
            throw new DraftValidationException("A valid environmentId is required.");
        }
        return environmentId;
    }

    private void rejectPublish(PublishProblemCommand command, PublishGateException rejected) {
        try {
            audit.record(ProblemAuditEntry.problemPublishRejected(command.actor().userId(),
                    command.actor().account(), rejected.reason().name(), command.problemId(),
                    command.requestId()));
        } catch (RuntimeException ignored) {
            // The refusal is already determined; a failed audit write must not replace it.
        }
    }

    private void rejectWithdraw(WithdrawProblemCommand command, String reason) {
        try {
            audit.record(ProblemAuditEntry.problemWithdrawRejected(command.actor().userId(),
                    command.actor().account(), reason, command.problemId(), command.requestId()));
        } catch (RuntimeException ignored) {
            // The refusal is already determined; a failed audit write must not replace it.
        }
    }
}
