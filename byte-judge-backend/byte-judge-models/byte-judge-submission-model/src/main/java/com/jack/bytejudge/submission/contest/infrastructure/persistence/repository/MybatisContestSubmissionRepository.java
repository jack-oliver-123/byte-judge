package com.jack.bytejudge.submission.contest.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.submission.contest.application.port.ContestSubmissionRepository;
import com.jack.bytejudge.submission.submission.infrastructure.persistence.mapper.SubmissionMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public final class MybatisContestSubmissionRepository implements ContestSubmissionRepository {
    private final SubmissionMapper mapper;
    private final IdentifierGenerator identifiers;

    public MybatisContestSubmissionRepository(SubmissionMapper mapper, IdentifierGenerator identifiers) {
        this.mapper = mapper;
        this.identifiers = identifiers;
    }

    @Override
    public Instant serverTime() {
        return mapper.serverTime();
    }

    @Override
    public Optional<ContestSubmissionRow> findByRequestKey(long userId, String requestKey) {
        return Optional.ofNullable(mapper.findContestByRequestKey(userId, requestKey));
    }

    @Override
    public long insert(ContestSubmissionRow row) {
        long id = identifiers.nextId(row).longValue();
        mapper.insertContest(new ContestSubmissionRow(id, row.userId(), row.problemId(),
                row.readVersionId(), row.environmentId(), row.language(), row.sourceCode(),
                row.requestKey(), row.payloadDigest(), row.scenario(), row.contestId(),
                row.verifiedVersionId(), row.verifiedEnvironmentId(), row.status(),
                row.effectiveVerdict(), row.resultRevision(), row.createdAt()));
        return id;
    }

    @Override
    public boolean complete(long submissionId, String verdict, String diagnostics) {
        if (mapper.hasRounds(submissionId) > 0) {
            return false;
        }
        if (mapper.completeAndRevise(submissionId, verdict) != 1) {
            return false;
        }
        mapper.insertRoundWithNo(identifiers.nextId(verdict).longValue(), submissionId, 1,
                verdict, diagnostics);
        return true;
    }

    @Override
    public boolean reviseOfficial(long contestId, long submissionId, String verdict) {
        if (mapper.reviseOfficial(contestId, submissionId, verdict) != 1) {
            return false;
        }
        int roundNo = mapper.maxRoundNo(submissionId) + 1;
        mapper.insertRoundWithNo(identifiers.nextId(verdict).longValue(), submissionId, roundNo,
                verdict, "REJUDGE");
        return true;
    }

    @Override
    public List<ContestSubmissionRow> findOfficial(long contestId) {
        return mapper.findOfficial(contestId);
    }

    @Override
    public int countActiveOfficial(long contestId) {
        return mapper.countActiveOfficial(contestId);
    }

    @Override
    public long sumResultRevision(long contestId) {
        return mapper.sumResultRevision(contestId);
    }
}
