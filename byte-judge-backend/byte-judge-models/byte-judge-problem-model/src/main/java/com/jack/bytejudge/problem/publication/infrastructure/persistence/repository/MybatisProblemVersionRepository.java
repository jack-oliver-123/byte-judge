package com.jack.bytejudge.problem.publication.infrastructure.persistence.repository;

import com.jack.bytejudge.problem.admin.domain.model.Difficulty;
import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersionStatus;
import com.jack.bytejudge.problem.publication.domain.model.SnapshotState;
import com.jack.bytejudge.problem.publication.domain.model.VersionSnapshot;
import com.jack.bytejudge.problem.publication.infrastructure.persistence.entity.ProblemVersionRow;
import com.jack.bytejudge.problem.publication.infrastructure.persistence.entity.VersionSnapshotRow;
import com.jack.bytejudge.problem.publication.infrastructure.persistence.mapper.ProblemVersionMapper;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** MyBatis adapter for version rows and the publication pointer. */
public final class MybatisProblemVersionRepository implements ProblemVersionRepository {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ProblemVersionMapper versions;

    public MybatisProblemVersionRepository(ProblemVersionMapper versions) {
        this.versions = versions;
    }

    @Override
    public Optional<ProblemVersion> findCurrent(long problemId) {
        return Optional.ofNullable(versions.findCurrent(problemId)).map(this::toVersion);
    }

    @Override
    public Optional<ProblemVersion> findLatestWithdrawn(long problemId) {
        return Optional.ofNullable(versions.findLatestWithdrawn(problemId)).map(this::toVersion);
    }

    @Override
    public int nextVersionNo(long problemId) {
        return versions.nextVersionNo(problemId);
    }

    @Override
    public long insert(NewProblemVersion version) {
        versions.insert(version.id(), version.problemId(), version.versionNo(), version.draftId(),
                version.draftRevision(), version.contentDigest(), version.language(),
                version.environmentId(), version.validationRoundId(), version.operatorId(),
                local(version.publishedAt()));
        return version.id();
    }

    @Override
    public boolean markWithdrawn(long versionId, long operatorId, Instant at) {
        return versions.markWithdrawn(versionId, operatorId, local(at)) == 1;
    }

    @Override
    public boolean attachPublishedVersion(long problemId, long versionId, Instant at) {
        return versions.attachPublishedVersion(problemId, versionId, local(at)) == 1;
    }

    @Override
    public boolean detachPublishedVersion(long problemId, long versionId, Instant at) {
        return versions.detachPublishedVersion(problemId, versionId, local(at)) == 1;
    }

    private static LocalDateTime local(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private ProblemVersion toVersion(ProblemVersionRow row) {
        return new ProblemVersion(row.id(), row.problemId(), row.versionNo(), row.draftId(),
                row.draftRevision(), row.contentDigest(), row.language(), row.environmentId(),
                row.validationRoundId(), SnapshotState.parse(row.snapshotState()),
                ProblemVersionStatus.valueOf(row.status()),
                row.publishedById(), instant(row.publishedAt()), row.withdrawnById(),
                instant(row.withdrawnAt()));
    }

    @Override
    public Optional<ProblemVersion> findByProblemAndVersionNo(long problemId, int versionNo) {
        return Optional.ofNullable(versions.findByProblemAndVersionNo(problemId, versionNo))
                .map(this::toVersion);
    }

    @Override
    public Optional<ProblemVersion> findById(long versionId) {
        return Optional.ofNullable(versions.findById(versionId)).map(this::toVersion);
    }

    @Override
    public void insertSnapshot(VersionSnapshot snapshot) {
        versions.insertSnapshot(snapshot.versionId(), snapshot.problemId(), snapshot.draftId(),
                snapshot.draftRevision(), snapshot.content().title(), snapshot.content().statement(),
                snapshot.content().inputDescription(), snapshot.content().outputDescription(),
                snapshot.content().difficulty() == null ? null
                        : snapshot.content().difficulty().name(),
                tagsJson(snapshot.content().tags()),
                snapshot.content().timeLimitCpuMs(), snapshot.content().timeLimitWallMs(),
                snapshot.content().memoryLimitMiB(), snapshot.language(),
                snapshot.environmentId(), snapshot.contentDigest());
        for (VersionSnapshot.SnapshotArtifact artifact : snapshot.artifacts()) {
            versions.insertSnapshotArtifact(snapshot.versionId(), artifact.artifactId(),
                    artifact.kind().name(), artifact.caseOrder(), artifact.displayOrder(),
                    artifact.contentDigest(), artifact.byteSize(), artifact.fileName());
        }
        for (VersionSnapshot.SnapshotProgram program : snapshot.programs()) {
            versions.insertSnapshotProgram(snapshot.versionId(), program.programId(),
                    program.language().name(), program.contentDigest(), program.byteSize(),
                    program.fileName());
        }
    }

    @Override
    public Optional<VersionSnapshot> findSnapshot(long versionId) {
        VersionSnapshotRow row = versions.findSnapshot(versionId);
        if (row == null) {
            return Optional.empty();
        }
        DraftContent content = DraftContent.of(row.title(), row.statement(),
                row.inputDescription(), row.outputDescription(),
                row.difficulty() == null ? null : Difficulty.valueOf(row.difficulty()),
                parseTags(row.tags()), row.timeLimitCpuMs(), row.timeLimitWallMs(),
                row.memoryLimitMiB());
        List<VersionSnapshot.SnapshotArtifact> artifacts =
                versions.findSnapshotArtifacts(versionId).stream()
                        .map(artifact -> new VersionSnapshot.SnapshotArtifact(artifact.artifactId(),
                                ArtifactKind.valueOf(artifact.kind()), artifact.caseOrder(),
                                artifact.displayOrder(), artifact.contentDigest(),
                                artifact.byteSize(), artifact.fileName()))
                        .toList();
        List<VersionSnapshot.SnapshotProgram> programs =
                versions.findSnapshotPrograms(versionId).stream()
                        .map(program -> new VersionSnapshot.SnapshotProgram(program.programId(),
                                ValidationLanguage.parse(program.language()),
                                program.contentDigest(), program.byteSize(), program.fileName()))
                        .toList();
        return Optional.of(new VersionSnapshot(row.versionId(), row.problemId(), row.draftId(),
                row.draftRevision(), content, row.language(), row.environmentId(),
                row.contentDigest(), artifacts, programs));
    }

    /**
     * The tags column is a JSON array. Serialising and parsing through one mapper keeps the stored
     * form and the read form identical, which matters because the fingerprint hashes the list.
     */
    private static String tagsJson(List<String> tags) {
        return JSON.writeValueAsString(tags == null ? List.of() : tags);
    }

    private static List<String> parseTags(String tags) {
        if (tags == null || tags.isBlank()) {
            return List.of();
        }
        return List.of(JSON.readValue(tags, String[].class));
    }
}
