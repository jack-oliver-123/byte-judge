package com.jack.bytejudge.submission.run.infrastructure.persistence.repository;

import com.jack.bytejudge.submission.run.application.port.RunRepository;
import com.jack.bytejudge.submission.run.infrastructure.persistence.mapper.RunMapper;
import java.util.Optional;

public final class MybatisRunRepository implements RunRepository {
    private final RunMapper mapper;

    public MybatisRunRepository(RunMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public long insert(RunRecord row) {
        mapper.insert(row);
        return row.id();
    }

    @Override
    public Optional<RunRecord> findByRequestKey(long userId, String requestKey) {
        return Optional.ofNullable(mapper.findByRequestKey(userId, requestKey));
    }

    @Override
    public Optional<RunRecord> findOwned(long userId, long runId) {
        return Optional.ofNullable(mapper.findOwned(userId, runId));
    }
}
