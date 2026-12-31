package com.jack.bytejudge.submission.submission.history.infrastructure.persistence.repository;

import com.jack.bytejudge.submission.submission.history.application.port.PracticeStatusRepository;
import com.jack.bytejudge.submission.submission.history.infrastructure.persistence.mapper.PracticeStatusMapper;
import java.util.Set;

public final class MybatisPracticeStatusRepository implements PracticeStatusRepository {
    private final PracticeStatusMapper mapper;

    public MybatisPracticeStatusRepository(PracticeStatusMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Set<String> verdictsFor(long userId, long problemId) {
        return Set.copyOf(mapper.verdictsFor(userId, problemId));
    }

    @Override
    public Set<Long> problemIdsWithAny(long userId) {
        return Set.copyOf(mapper.problemIdsWithAny(userId));
    }

    @Override
    public Set<Long> problemIdsWithAc(long userId) {
        return Set.copyOf(mapper.problemIdsWithAc(userId));
    }
}
