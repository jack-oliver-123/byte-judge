package com.jack.bytejudge.problem.program.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.jack.bytejudge.problem.program.domain.ProgramSlotOccupiedException;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.program.infrastructure.persistence.entity.ProgramInsertRow;
import com.jack.bytejudge.problem.program.infrastructure.persistence.entity.ProgramRow;
import com.jack.bytejudge.problem.program.infrastructure.persistence.mapper.ProblemDraftProgramMapper;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import org.springframework.dao.DuplicateKeyException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/**
 * Program adapter. Identifiers are generated here, inside the caller's write transaction, so the
 * application layer never depends on the identifier implementation.
 */
public final class MybatisDraftProgramRepository implements DraftProgramRepository {
    private final ProblemDraftProgramMapper mapper;
    private final IdentifierGenerator identifiers;

    public MybatisDraftProgramRepository(ProblemDraftProgramMapper mapper,
                                         IdentifierGenerator identifiers) {
        this.mapper = mapper;
        this.identifiers = identifiers;
    }

    @Override
    public Optional<DraftProgram> find(long draftId, ValidationLanguage language) {
        return Optional.ofNullable(mapper.find(draftId, language.name()))
                .map(row -> toProgram(row, draftId));
    }

    @Override
    public List<DraftProgram> findByDraftId(long draftId) {
        return mapper.findByDraftId(draftId).stream()
                .map(row -> toProgram(row, draftId))
                .toList();
    }

    @Override
    public long insert(NewProgram program) {
        long id = identifiers.nextId(program).longValue();
        try {
            mapper.insert(new ProgramInsertRow(id, program.draftId(), program.language().name(),
                    program.contentDigest(), program.byteSize(), program.fileName(),
                    program.operatorId()));
        } catch (DuplicateKeyException raced) {
            // Two registrations passed the pre-check; the unique slot key is the final arbiter.
            throw new ProgramSlotOccupiedException();
        }
        return id;
    }

    @Override
    public boolean replaceContent(long draftId, ValidationLanguage language, String contentDigest,
                                  long byteSize, String fileName, long updatedById) {
        return mapper.replaceContent(draftId, language.name(), contentDigest, byteSize, fileName,
                updatedById) == 1;
    }

    @Override
    public boolean delete(long draftId, ValidationLanguage language) {
        return mapper.delete(draftId, language.name()) == 1;
    }

    private static DraftProgram toProgram(ProgramRow row, long draftId) {
        return new DraftProgram(row.id(), draftId, ValidationLanguage.valueOf(row.language()),
                row.contentDigest(), row.byteSize(), row.fileName(), instant(row.updatedAt()));
    }

    private static Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
