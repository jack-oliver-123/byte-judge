package com.jack.bytejudge.problem.access.infrastructure.persistence.repository;

import com.jack.bytejudge.problem.access.application.port.PublicProblemRepository;
import com.jack.bytejudge.problem.access.infrastructure.persistence.mapper.PublicProblemMapper;
import com.jack.bytejudge.problem.access.infrastructure.persistence.mapper.PublicProblemMapper.PublicProblemRow;

import java.util.List;
import java.util.Optional;

/** MyBatis adapter: maps read-only public rows to the application port. */
public final class MybatisPublicProblemRepository implements PublicProblemRepository {
    private final PublicProblemMapper mapper;

    public MybatisPublicProblemRepository(PublicProblemMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<PublishedRow> findPage(List<String> keywords, String difficulty, List<String> tags,
                                       long offset, int limit) {
        return mapper.findPage(keywords, difficulty, tags, offset, limit).stream().map(this::toRow).toList();
    }

    @Override
    public List<PublishedRow> findAll(List<String> keywords, String difficulty, List<String> tags) {
        return mapper.findAll(keywords, difficulty, tags).stream().map(this::toRow).toList();
    }

    @Override
    public long count(List<String> keywords, String difficulty, List<String> tags) {
        return mapper.count(keywords, difficulty, tags);
    }

    @Override
    public Optional<PublishedRow> findVisible(long problemId) {
        return Optional.ofNullable(mapper.findVisible(problemId)).map(this::toRow);
    }

    @Override
    public Long previousProblemId(long problemNo) {
        return mapper.previousProblemId(problemNo);
    }

    @Override
    public Long nextProblemId(long problemNo) {
        return mapper.nextProblemId(problemNo);
    }

    private PublishedRow toRow(PublicProblemRow row) {
        return new PublishedRow(row.problemId(), row.versionId(), row.problemNo(), row.versionNo(), row.title(),
                row.difficulty(), row.tagList());
    }
}
