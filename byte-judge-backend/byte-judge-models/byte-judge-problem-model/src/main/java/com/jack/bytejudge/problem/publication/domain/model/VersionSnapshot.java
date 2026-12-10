package com.jack.bytejudge.problem.publication.domain.model;

import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * What a published version was proven against, frozen at publish time (FR-11: 旧发布版本继续服务).
 *
 * <p>The {@code problem_version} row records <em>that</em> a publication happened — revision,
 * fingerprint, language, environment, proving round. It does not record the material, so once the
 * draft is edited again the row alone can no longer be served. This record is that missing
 * material: the draft text fields, the ordered test-point list and the validation-program list, as
 * they stood when the gate passed.
 *
 * <p>Bytes are referenced, never copied. Test data and programs already live on the
 * content-addressed volume, so an entry keeps the digest, the size and the display name; the read
 * path resolves the digest through the store, which re-verifies digest and size. Duplicating bytes
 * per version would multiply storage by the version count and let a snapshot disagree with the
 * volume about what the file is.
 *
 * <p>The record is immutable and complete: it carries everything
 * {@link com.jack.bytejudge.problem.validation.domain.model.ValidationContentDigest} covers, so
 * {@link #rebuildContentDigest()} can reproduce the published fingerprint exactly. A field that
 * the digest includes but the snapshot dropped would make that comparison silently weaker, so the
 * two lists carry every digest input ({@code artifactId} included, {@code fileName} excluded
 * because the digest excludes it).
 */
public record VersionSnapshot(long versionId, long problemId, long draftId, long draftRevision,
                              DraftContent content, String language, String environmentId,
                              String contentDigest, List<SnapshotArtifact> artifacts,
                              List<SnapshotProgram> programs) {

    /** Canonical order: exactly the order the fingerprint hashes the list in. */
    private static final Comparator<SnapshotArtifact> ARTIFACT_ORDER =
            Comparator.comparing((SnapshotArtifact artifact) -> artifact.kind().name())
                    .thenComparingInt(SnapshotArtifact::caseOrder)
                    .thenComparingInt(SnapshotArtifact::displayOrder)
                    .thenComparingLong(SnapshotArtifact::artifactId);
    private static final Comparator<SnapshotProgram> PROGRAM_ORDER =
            Comparator.comparing((SnapshotProgram program) -> program.language().name())
                    .thenComparing(SnapshotProgram::contentDigest);

    public VersionSnapshot {
        if (content == null) {
            throw new IllegalArgumentException("A version snapshot requires draft content.");
        }
        if (language == null || environmentId == null || contentDigest == null) {
            throw new IllegalArgumentException(
                    "A version snapshot requires language, environmentId and contentDigest.");
        }
        // Sorted on construction so the persisted order and the rebuilt order cannot diverge: the
        // adapter writes these lists as they are, and the read path sorts again on load.
        List<SnapshotArtifact> sortedArtifacts = new ArrayList<>(artifacts == null ? List.of() : artifacts);
        sortedArtifacts.sort(ARTIFACT_ORDER);
        List<SnapshotProgram> sortedPrograms = new ArrayList<>(programs == null ? List.of() : programs);
        sortedPrograms.sort(PROGRAM_ORDER);
        artifacts = List.copyOf(sortedArtifacts);
        programs = List.copyOf(sortedPrograms);
    }

    /**
     * Freezes the rows a publish just validated into a snapshot. Pure: it reads only its arguments,
     * so the publish transaction and any test produce a byte-identical snapshot from the same input.
     */
    public static VersionSnapshot capture(long versionId,
                                          com.jack.bytejudge.problem.admin.domain.model.ProblemDetailRecord detail,
                                          List<com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest> artifacts,
                                          List<com.jack.bytejudge.problem.program.domain.model.DraftProgram> masterPrograms,
                                          String language, String environmentId,
                                          String contentDigest) {
        List<SnapshotArtifact> frozenArtifacts = artifacts.stream()
                .map(artifact -> new SnapshotArtifact(artifact.id(), artifact.kind(),
                        artifact.caseOrder(), artifact.displayOrder(), artifact.contentDigest(),
                        artifact.byteSize(), artifact.fileName()))
                .toList();
        List<SnapshotProgram> frozenPrograms = masterPrograms.stream()
                .map(program -> new SnapshotProgram(program.id(), program.language(),
                        program.contentDigest(), program.byteSize(), program.fileName()))
                .toList();
        return new VersionSnapshot(versionId, detail.problemId(), detail.draft().id(),
                detail.draft().revision(), detail.draft().content(), language, environmentId,
                contentDigest, frozenArtifacts, frozenPrograms);
    }

    /**
     * The fingerprint these frozen rows rebuild. Comparing it with {@link #contentDigest} is what
     * lets the read path fail loudly instead of serving content that is not what was published.
     * {@link SnapshotArtifact} and {@link SnapshotProgram} exist partly so this conversion is
     * total: a snapshot can be handed back to the digest algorithm without touching live rows.
     */
    public String rebuildContentDigest() {
        return com.jack.bytejudge.problem.validation.domain.model.ValidationContentDigest.compute(
                content,
                artifacts.stream().map(SnapshotArtifact::toManifest).toList(),
                programs.stream().map(SnapshotProgram::toDraftProgram).toList(),
                language, environmentId);
    }

    /** One frozen test-point reference; identity + size facts, never bytes. */
    public record SnapshotArtifact(long artifactId, ArtifactKind kind, int caseOrder,
                                   int displayOrder, String contentDigest, long byteSize,
                                   String fileName) {

        public com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest toManifest() {
            return new com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest(
                    artifactId, contentDigest, byteSize, fileName, kind, caseOrder, displayOrder);
        }
    }

    /** One frozen validation-program reference; identity + size facts, never bytes. */
    public record SnapshotProgram(long programId, ValidationLanguage language, String contentDigest,
                                  long byteSize, String fileName) {

        public DraftProgram toDraftProgram() {
            // updatedAt is display metadata the digest ignores; a fixed instant keeps the
            // conversion deterministic so the rebuilt fingerprint is stable.
            return new DraftProgram(programId, 0L, language, contentDigest, byteSize, fileName,
                    java.time.Instant.EPOCH);
        }
    }
}