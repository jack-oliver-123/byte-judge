package com.jack.bytejudge.problem.publication.infrastructure.persistence.repository;

import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersionStatus;
import com.jack.bytejudge.problem.publication.infrastructure.persistence.entity.ProblemVersionRow;
import com.jack.bytejudge.problem.publication.infrastructure.persistence.mapper.ProblemVersionMapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

/** MyBatis adapter for version rows and the publication pointer. */
public final class MybatisProblemVersionRepository implements ProblemVersionRepository {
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
                row.validationRoundId(), ProblemVersionStatus.valueOf(row.status()),
                row.publishedById(), instant(row.publishedAt()), row.withdrawnById(),
                instant(row.withdrawnAt()));
    }
}
