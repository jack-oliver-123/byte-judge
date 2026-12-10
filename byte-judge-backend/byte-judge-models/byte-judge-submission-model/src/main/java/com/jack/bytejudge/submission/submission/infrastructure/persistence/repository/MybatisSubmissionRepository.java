package com.jack.bytejudge.submission.submission.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository;
import com.jack.bytejudge.submission.submission.infrastructure.persistence.mapper.SubmissionMapper;
import java.util.List;
import java.util.Optional;

/** MyBatis adapter; ownership stays in SQL rather than being filtered after the read. */
public final class MybatisSubmissionRepository implements SubmissionRepository {
    private final SubmissionMapper mapper;
    private final IdentifierGenerator identifiers;

    public MybatisSubmissionRepository(SubmissionMapper mapper, IdentifierGenerator identifiers) {
        this.mapper = mapper;
        this.identifiers = identifiers;
    }

    @Override
    public Optional<Long> findByRequestKey(long userId, String requestKey) {
        return Optional.ofNullable(mapper.findByRequestKey(userId, requestKey))
                .map(SubmissionMapper.DigestRow::id);
    }

    @Override
    public long insert(SubmissionRecord record) {
        long id = identifiers.nextId(record).longValue();
        mapper.insert(new SubmissionRecord(id, record.userId(), record.problemId(),
                record.readVersionId(), record.environmentId(), record.language(),
                record.sourceCode(), record.requestKey(), record.payloadDigest(), record.scenario(),
                record.status(), record.effectiveVerdict(), record.createdAt()));
        return id;
    }

    @Override
    public Optional<SubmissionRecord> findOwned(long userId, long submissionId) {
        return Optional.ofNullable(mapper.findOwned(userId, submissionId));
    }

    @Override
    public List<SubmissionRecord> findPage(long userId, long problemId, String verdict,
                                           long offset, int limit) {
        return mapper.findPage(userId, problemId, verdict, offset, limit);
    }

    @Override
    public long count(long userId, long problemId, String verdict) {
        return mapper.count(userId, problemId, verdict);
    }

    @Override
    public Aggregate aggregate(long userId) {
        return new Aggregate(mapper.countAll(userId), mapper.count(userId, 0L, "AC"),
                mapper.findPassedProblemIds(userId));
    }

    @Override
    public List<RoundRecord> findRounds(long userId, long submissionId) {
        return mapper.findRounds(userId, submissionId);
    }

    @Override
    public boolean complete(long submissionId, String verdict, String diagnostics) {
        if (mapper.hasRounds(submissionId) > 0) {
            return false; // a terminal result is immutable
        }
        if (mapper.finish(submissionId, verdict) != 1) {
            return false;
        }
        mapper.insertRound(identifiers.nextId(verdict).longValue(), submissionId, verdict, diagnostics);
        return true;
    }

    @Override
    public boolean hasRound(long submissionId) {
        return mapper.hasRounds(submissionId) > 0;
    }
}
