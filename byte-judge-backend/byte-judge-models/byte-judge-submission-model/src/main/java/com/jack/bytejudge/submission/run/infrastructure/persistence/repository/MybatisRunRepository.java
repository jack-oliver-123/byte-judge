package com.jack.bytejudge.submission.run.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.submission.run.application.port.RunRepository;
import com.jack.bytejudge.submission.run.infrastructure.persistence.mapper.RunMapper;
import java.util.Optional;

public final class MybatisRunRepository implements RunRepository {
    private final RunMapper mapper;
    private final IdentifierGenerator identifiers;

    public MybatisRunRepository(RunMapper mapper, IdentifierGenerator identifiers) {
        this.mapper = mapper;
        this.identifiers = identifiers;
    }

    @Override
    public long insert(RunRecord row) {
        long id = identifiers.nextId(row).longValue();
        mapper.insert(new RunRecord(id, row.userId(), row.problemId(), row.sourceCode(),
                row.customInput(), row.requestKey(), row.payloadDigest(), row.status(),
                row.verdict(), row.stdout(), row.stderr(), row.stdoutTruncated(),
                row.stderrTruncated(), row.createdAt()));
        return id;
    }

    @Override
    public Optional<RunRecord> findByRequestKey(long userId, String requestKey) {
        return Optional.ofNullable(mapper.findByRequestKey(userId, requestKey));
    }

    @Override
    public Optional<RunRecord> findOwned(long userId, long runId) {
        return Optional.ofNullable(mapper.findOwned(userId, runId));
    }

    @Override
    public boolean complete(long runId, String verdict, String stdout, String stderr,
                            boolean stdoutTruncated, boolean stderrTruncated) {
        return mapper.complete(runId, verdict, stdout, stderr, stdoutTruncated, stderrTruncated) == 1;
    }
}
