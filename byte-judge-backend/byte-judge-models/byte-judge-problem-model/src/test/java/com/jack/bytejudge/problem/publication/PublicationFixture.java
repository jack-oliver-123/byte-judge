package com.jack.bytejudge.problem.publication;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.problem.admin.application.AdminActor;
import com.jack.bytejudge.problem.admin.domain.model.Difficulty;
import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.admin.domain.model.ProblemDetailRecord;
import com.jack.bytejudge.problem.admin.domain.model.ProblemDraft;
import com.jack.bytejudge.problem.admin.domain.model.ProblemListItem;
import com.jack.bytejudge.problem.admin.domain.model.ProblemStatus;
import com.jack.bytejudge.problem.admin.domain.repository.ProblemDraftRepository;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.artifact.domain.model.ProblemArtifact;
import com.jack.bytejudge.problem.artifact.domain.repository.ArtifactManifestRepository;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository.NewProgram;
import com.jack.bytejudge.problem.publication.application.ProblemPublicationService;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository.NewProblemVersion;
import com.jack.bytejudge.problem.publication.application.port.PublicationUnitOfWork;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersionStatus;
import com.jack.bytejudge.problem.publication.domain.model.SnapshotState;
import com.jack.bytejudge.problem.publication.domain.model.VersionSnapshot;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.CaseVerdict;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.NewValidationCaseResult;
import com.jack.bytejudge.problem.validation.application.port.ValidationRoundRepository.NewValidationRound;
import com.jack.bytejudge.problem.validation.domain.model.ValidationCaseResult;
import com.jack.bytejudge.problem.validation.domain.model.ValidationContentDigest;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import com.jack.bytejudge.problem.validation.domain.model.ValidationRound;
import com.jack.bytejudge.problem.validation.domain.model.ValidationStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * In-memory doubles for every port the publication feature reads, shared by the service test and
 * the controller test. They are deliberately small: each one implements only what the gate uses and
 * throws for the rest, so a new dependency in the service shows up as a failing test rather than as
 * a silently permissive stub.
 */
public final class PublicationFixture {
    public static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");
    public static final AdminActor ACTOR = new AdminActor(9L, "admin");
    public static final String ENV = "java-21-local";
    private static final String HASH = "a".repeat(64);
    private static final String PROGRAM_DIGEST = "c".repeat(64);

    public final FakeDrafts drafts = new FakeDrafts();
    public final FakeManifests manifests = new FakeManifests();
    public final FakePrograms programs = new FakePrograms();
    public final FakeRounds rounds = new FakeRounds();
    public final FakeVersions versions = new FakeVersions();
    public final RecordingAudit audit = new RecordingAudit();

    public ProblemPublicationService service() {
        return new ProblemPublicationService(drafts, manifests, programs, rounds, versions, audit,
                new DirectUnitOfWork(), new FixedIdentifiers(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /** The fingerprint the service recomputes from these rows; asserting it keeps tests honest. */
    public String digest() {
        return digest(ENV);
    }

    public String digest(String environmentId) {
        return ValidationContentDigest.compute(drafts.content, manifests.liveByDraft, programs.live,
                "JAVA_21", environmentId);
    }

    public static DraftContent baseContent() {
        return DraftContent.of("Two Sum", "statement", "input", "output", Difficulty.EASY,
                List.of("tag"), 1000, 2000, 256);
    }

    private static ArtifactManifest artifact(long id, ArtifactKind kind, int caseOrder) {
        return new ArtifactManifest(id, HASH, 4L, "case.txt", kind, caseOrder, 0);
    }

    public static final class RecordingAudit implements ProblemAudit {
        public final List<ProblemAuditEntry> entries = new ArrayList<>();

        @Override
        public void record(ProblemAuditEntry entry) {
            entries.add(entry);
        }
    }

    private static final class DirectUnitOfWork implements PublicationUnitOfWork {
        @Override
        public <T> T execute(Supplier<T> work) {
            return work.get();
        }
    }

    private static final class FixedIdentifiers implements IdentifierGenerator {
        private long next = 500L;

        @Override
        public Number nextId(Object entity) {
            return next++;
        }
    }

    public static final class FakeDrafts implements ProblemDraftRepository {
        public long revision = 3L;
        public ProblemStatus status = ProblemStatus.DRAFT;
        public boolean everPublished;
        public boolean deleted;
        public DraftContent content = baseContent();

        private ProblemDetailRecord detail() {
            ProblemDraft draft = new ProblemDraft(22L, 11L, revision, content, 7L, 7L, NOW, NOW,
                    deleted);
            return new ProblemDetailRecord(11L, 1000, status, everPublished, 7L, NOW, draft,
                    deleted);
        }

        @Override public Optional<ProblemDetailRecord> findDetail(long problemId) { return Optional.of(detail()); }
        @Override public Optional<ProblemDetailRecord> lockDetail(long problemId) { return Optional.of(detail()); }
        @Override public int allocateProblemNo() { throw new UnsupportedOperationException(); }
        @Override public long insertProblem(int problemNo, long createdById) { throw new UnsupportedOperationException(); }
        @Override public long insertDraft(long problemId, DraftContent content, long createdById) { throw new UnsupportedOperationException(); }
        @Override public void attachDraft(long problemId, long draftId) { throw new UnsupportedOperationException(); }
        @Override public boolean updateDraft(long problemId, long draftId, long expectedRevision, DraftContent content, long updatedById) { throw new UnsupportedOperationException(); }
        @Override public boolean advanceRevision(long draftId, long expectedRevision) { throw new UnsupportedOperationException(); }
        @Override public boolean markDeleted(long problemId, long draftId, long updatedById) { throw new UnsupportedOperationException(); }
        @Override public List<ProblemListItem> findPage(String escapedTitle, Difficulty difficulty, boolean includeDeleted, long offset, int limit) { return List.of(); }
        @Override public long count(String escapedTitle, Difficulty difficulty, boolean includeDeleted) { return 0; }
        @Override public LockedDraft lockLiveDraft(long problemId) { throw new UnsupportedOperationException(); }
    }

    public static final class FakeManifests implements ArtifactManifestRepository {
        public final List<ArtifactManifest> liveByDraft = new ArrayList<>(List.of(
                artifact(1L, ArtifactKind.SAMPLE_INPUT, 1),
                artifact(2L, ArtifactKind.SAMPLE_OUTPUT, 1),
                artifact(3L, ArtifactKind.HIDDEN_INPUT, 2),
                artifact(4L, ArtifactKind.HIDDEN_OUTPUT, 2)));

        @Override public List<ArtifactManifest> findLiveByDraftId(long draftId) { return liveByDraft; }
        @Override public List<ArtifactManifest> findLiveByProblemId(long problemId) { return liveByDraft; }
        @Override public boolean liveSlotExists(long draftId, ArtifactKind kind, int caseOrder) { return false; }
        @Override public boolean liveGroupExists(long draftId, ArtifactKind kind, int caseOrder) { return false; }
        @Override public int countLiveGroups(long draftId) { return 0; }
        @Override public long insert(ProblemArtifact artifact) { throw new UnsupportedOperationException(); }
        @Override public Optional<ArtifactManifest> findLiveById(long draftId, long artifactId) { return Optional.empty(); }
        @Override public boolean updateContent(long draftId, long artifactId, String contentDigest, long byteSize, String fileName) { throw new UnsupportedOperationException(); }
        @Override public boolean deleteLive(long draftId, long artifactId) { throw new UnsupportedOperationException(); }
        @Override public boolean updateDisplayOrder(long draftId, long artifactId, int displayOrder) { throw new UnsupportedOperationException(); }
    }

    public static final class FakePrograms implements DraftProgramRepository {
        public final List<DraftProgram> live = new ArrayList<>(List.of(new DraftProgram(31L, 22L,
                ValidationLanguage.JAVA_21, PROGRAM_DIGEST, 12L, "Validation.java", NOW)));

        @Override public List<DraftProgram> findByDraftId(long draftId) { return live; }
        @Override public Optional<DraftProgram> find(long draftId, ValidationLanguage language) { return live.stream().filter(program -> program.language() == language).findFirst(); }
        @Override public long insert(NewProgram program) { throw new UnsupportedOperationException(); }
        @Override public boolean replaceContent(long draftId, ValidationLanguage language, String contentDigest, long byteSize, String fileName, long updatedById) { throw new UnsupportedOperationException(); }
        @Override public boolean delete(long draftId, ValidationLanguage language) { throw new UnsupportedOperationException(); }
    }

    /** Only the two gate lookups are exercised; the rest of the port is out of scope for publication. */
    public static final class FakeRounds implements ValidationRoundRepository {
        public final List<ValidationRound> rounds = new ArrayList<>();
        private long nextId = 700L;

        public void pass(long revision, String digest, String environment) {
            add(revision, digest, environment, ValidationStatus.PASSED);
        }

        public void fail(long revision, String digest, String environment) {
            add(revision, digest, environment, ValidationStatus.FAILED);
        }

        private void add(long revision, String digest, String environment, ValidationStatus status) {
            rounds.add(new ValidationRound(nextId++, 11L, 22L, revision, digest, "JAVA_21",
                    environment, 1, status, NOW, NOW,
                    status == ValidationStatus.PASSED ? "ALL_AC" : null, null, 9L, NOW, 9L, NOW));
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

        @Override public int nextRoundNo(long draftId, long draftRevision, String contentDigest, String language, String environmentId) { throw new UnsupportedOperationException(); }
        @Override public long insertRound(NewValidationRound round) { throw new UnsupportedOperationException(); }
        @Override public void insertCaseResults(long roundId, List<NewValidationCaseResult> cases) { throw new UnsupportedOperationException(); }
        @Override public Optional<ValidationRound> lockRound(long problemId, long roundId) { throw new UnsupportedOperationException(); }
        @Override public Optional<ValidationRound> findLatest(long problemId) { throw new UnsupportedOperationException(); }
        @Override public Optional<ValidationRound> findRound(long problemId, long roundId) { throw new UnsupportedOperationException(); }
        @Override public List<ValidationCaseResult> findCaseResults(long roundId) { throw new UnsupportedOperationException(); }
        @Override public Optional<ValidationRound> findLatestInvalidated(long problemId) { throw new UnsupportedOperationException(); }
        @Override public int invalidateDraft(long problemId, long draftId, Instant at, long operatorId, String reason) { throw new UnsupportedOperationException(); }
        @Override public boolean finishRound(long roundId, ValidationStatus status, String resultSummary, String failureReason, Instant at, long operatorId) { throw new UnsupportedOperationException(); }
        @Override public void writeCaseVerdicts(long roundId, List<CaseVerdict> verdicts) { throw new UnsupportedOperationException(); }
    }

    /**
     * Version rows plus the problem pointer. Inner (not static) on purpose: the real adapter moves
     * {@code problem.status}/{@code currentVersionId} in the same statements, so the double must
     * move the problem row too or the service would observe a state the database cannot produce.
     */
    public final class FakeVersions implements ProblemVersionRepository {
        public final List<ProblemVersion> rows = new ArrayList<>();
        /** Snapshots keyed by version, mirroring the one-row-per-version primary key. */
        public final Map<Long, VersionSnapshot> snapshots = new LinkedHashMap<>();
        /** Counts snapshot writes so an idempotent publish can be shown not to repeat one. */
        public int snapshotWrites;
        public Long currentVersionId;

        @Override
        public Optional<ProblemVersion> findCurrent(long problemId) {
            return rows.stream()
                    .filter(row -> currentVersionId != null && row.id() == currentVersionId)
                    .filter(ProblemVersion::isServed)
                    .findFirst();
        }

        @Override
        public Optional<ProblemVersion> findByProblemAndVersionNo(long problemId, int versionNo) {
            return rows.stream().filter(row -> row.versionNo() == versionNo).findFirst();
        }

        @Override
        public Optional<ProblemVersion> findById(long versionId) {
            return rows.stream().filter(row -> row.id() == versionId).findFirst();
        }

        @Override
        public void insertSnapshot(VersionSnapshot snapshot) {
            if (snapshots.putIfAbsent(snapshot.versionId(), snapshot) != null) {
                throw new org.springframework.dao.DuplicateKeyException(
                        "snapshot already exists for version " + snapshot.versionId());
            }
            snapshotWrites++;
        }

        @Override
        public Optional<VersionSnapshot> findSnapshot(long versionId) {
            return Optional.ofNullable(snapshots.get(versionId));
        }

        @Override
        public Optional<ProblemVersion> findLatestWithdrawn(long problemId) {
            return rows.reversed().stream()
                    .filter(row -> row.status() == ProblemVersionStatus.WITHDRAWN)
                    .findFirst();
        }

        @Override
        public int nextVersionNo(long problemId) {
            return rows.size() + 1;
        }

        @Override
        public long insert(NewProblemVersion version) {
            rows.add(new ProblemVersion(version.id(), version.problemId(), version.versionNo(),
                    version.draftId(), version.draftRevision(), version.contentDigest(),
                    version.language(), version.environmentId(), version.validationRoundId(),
                    SnapshotState.CAPTURED,
                    ProblemVersionStatus.PUBLISHED, version.operatorId(), version.publishedAt(),
                    null, null));
            currentVersionId = version.id();
            return version.id();
        }

        @Override
        public boolean markWithdrawn(long versionId, long operatorId, Instant at) {
            for (int index = 0; index < rows.size(); index++) {
                ProblemVersion row = rows.get(index);
                if (row.id() != versionId || !row.isServed()) {
                    continue;
                }
                rows.set(index, new ProblemVersion(row.id(), row.problemId(), row.versionNo(),
                        row.draftId(), row.draftRevision(), row.contentDigest(), row.language(),
                        row.environmentId(), row.validationRoundId(), row.snapshotState(),
                        ProblemVersionStatus.WITHDRAWN, row.publishedById(), row.publishedAt(),
                        operatorId, at));
                return true;
            }
            return false;
        }

        @Override
        public boolean attachPublishedVersion(long problemId, long versionId, Instant at) {
            if (drafts.status != ProblemStatus.DRAFT) {
                return false;
            }
            drafts.status = ProblemStatus.PUBLISHED;
            drafts.everPublished = true;
            currentVersionId = versionId;
            return true;
        }

        @Override
        public boolean detachPublishedVersion(long problemId, long versionId, Instant at) {
            if (drafts.status != ProblemStatus.PUBLISHED || currentVersionId == null
                    || currentVersionId != versionId) {
                return false;
            }
            drafts.status = ProblemStatus.DRAFT;
            currentVersionId = null;
            return true;
        }
    }
}
