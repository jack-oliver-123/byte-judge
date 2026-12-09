package com.jack.bytejudge.problem.publication.application;

import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.admin.domain.model.ProblemDetailRecord;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.artifact.domain.repository.ArtifactManifestRepository;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository;
import com.jack.bytejudge.problem.publication.application.result.PublishedContent;
import com.jack.bytejudge.problem.publication.domain.UnreadableVersionException;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;
import com.jack.bytejudge.problem.publication.domain.model.VersionSnapshot;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Reads a published version's own content back (FR-11: 旧发布版本继续服务), and builds the snapshot
 * the publish transaction writes.
 *
 * <p>The read path is deliberately per version and never touches the live draft. The draft is
 * exactly what changed; consulting it is the original defect, so the only inputs here are the
 * version row, the snapshot rows and the content-addressed volume.
 *
 * <p>Three checks stand between the snapshot and the caller:
 * <ol>
 *   <li>the version row says {@code CAPTURED}; a pre-V9 row is refused as unrecoverable rather
 *       than reconstructed from the draft;
 *   <li>the snapshot exists and its rows rebuild the published fingerprint — a snapshot that lost
 *       a field fails here instead of serving partial content;
 *   <li>every referenced object reads back from the store, and {@code read(digest, size)} verifies
 *       both the digest and the size, so altered or missing bytes fail rather than come back empty.
 * </ol>
 */
public final class ProblemVersionSnapshotService {
    private final ProblemVersionRepository versions;
    private final ArtifactManifestRepository manifests;
    private final DraftProgramRepository programs;
    private final ArtifactStore store;

    public ProblemVersionSnapshotService(ProblemVersionRepository versions,
                                         ArtifactManifestRepository manifests,
                                         DraftProgramRepository programs, ArtifactStore store) {
        this.versions = versions;
        this.manifests = manifests;
        this.programs = programs;
        this.store = store;
    }

    /**
     * Builds the snapshot for a version being published, from the rows the gate just validated.
     * Called inside the publish transaction with the same {@code detail}/{@code artifacts}/
     * {@code programs} the fingerprint was computed from, so the snapshot cannot describe a
     * different revision than the one that was proven.
     */
    public VersionSnapshot build(long versionId, ProblemDetailRecord detail,
                                 List<ArtifactManifest> artifacts, List<DraftProgram> masterPrograms,
                                 String language, String environmentId, String contentDigest) {
        return VersionSnapshot.capture(versionId, detail, artifacts, masterPrograms, language,
                environmentId, contentDigest);
    }

    /** The served version of a problem, read from its own snapshot. */
    public PublishedContent readServed(long problemId) {
        ProblemVersion version = versions.findCurrent(problemId)
                .filter(ProblemVersion::isServed)
                .orElseThrow(() -> new UnreadableVersionException(
                        UnreadableVersionException.Reason.LEGACY_UNRECOVERABLE, 0L,
                        "no version is being served"));
        return read(version);
    }

    /** A specific historical version by number, served or withdrawn. */
    public PublishedContent read(long problemId, int versionNo) {
        ProblemVersion version = versions.findByProblemAndVersionNo(problemId, versionNo)
                .orElseThrow(() -> new UnreadableVersionException(
                        UnreadableVersionException.Reason.SNAPSHOT_MISSING, 0L,
                        "version " + versionNo + " of problem " + problemId + " does not exist"));
        return read(version);
    }

    /** One version, read from its own snapshot; never falls back to the live draft. */
    public PublishedContent read(ProblemVersion version) {
        if (!version.isContentReadable()) {
            throw new UnreadableVersionException(
                    UnreadableVersionException.Reason.LEGACY_UNRECOVERABLE, version.id(),
                    version.versionNo() <= 0 ? null : "version " + version.versionNo());
        }
        VersionSnapshot snapshot = versions.findSnapshot(version.id())
                .orElseThrow(() -> new UnreadableVersionException(
                        UnreadableVersionException.Reason.SNAPSHOT_MISSING, version.id(), null));

        // The snapshot must rebuild the fingerprint that was published, otherwise it is not the
        // content this version was proven against and serving it would be quietly wrong.
        String rebuilt;
        try {
            rebuilt = snapshot.rebuildContentDigest();
        } catch (RuntimeException failure) {
            throw new UnreadableVersionException(UnreadableVersionException.Reason.DIGEST_MISMATCH,
                    version.id(), failure.getMessage());
        }
        if (!rebuilt.equals(version.contentDigest())) {
            throw new UnreadableVersionException(UnreadableVersionException.Reason.DIGEST_MISMATCH,
                    version.id(), "rebuilt " + rebuilt + " but published " + version.contentDigest());
        }

        List<PublishedContent.ResolvedArtifact> resolvedArtifacts = new ArrayList<>();
        for (VersionSnapshot.SnapshotArtifact artifact : snapshot.artifacts()) {
            // read() verifies digest and size; a missing or altered object throws here.
            byte[] bytes = store.read(artifact.contentDigest(), artifact.byteSize());
            resolvedArtifacts.add(new PublishedContent.ResolvedArtifact(artifact.kind(),
                    artifact.caseOrder(), artifact.displayOrder(), artifact.artifactId(),
                    artifact.contentDigest(), artifact.byteSize(), artifact.fileName(), bytes));
        }
        List<PublishedContent.ResolvedProgram> resolvedPrograms = new ArrayList<>();
        for (VersionSnapshot.SnapshotProgram program : snapshot.programs()) {
            byte[] bytes = store.read(program.contentDigest(), program.byteSize());
            resolvedPrograms.add(new PublishedContent.ResolvedProgram(program.language(),
                    program.programId(), program.contentDigest(), program.byteSize(),
                    program.fileName(), bytes));
        }
        return new PublishedContent(version, snapshot, resolvedArtifacts, resolvedPrograms);
    }

    /**
     * The validation program a version was published with, for one language. The judge and the
     * validation executor need the exact program bytes the version was proven against, and this is
     * the only way to obtain them once the draft's program has been replaced.
     */
    public Optional<PublishedContent.ResolvedProgram> readProgram(long versionId,
                                                                  ValidationLanguage language) {
        ProblemVersion version = versions.findById(versionId)
                .orElseThrow(() -> new UnreadableVersionException(
                        UnreadableVersionException.Reason.SNAPSHOT_MISSING, versionId, null));
        return read(version).programs().stream()
                .filter(program -> program.language() == language)
                .findFirst();
    }

    /** The draft fields a version froze, without reading any bytes; useful for list views. */
    public DraftContent content(ProblemVersion version) {
        return read(version).content();
    }
}