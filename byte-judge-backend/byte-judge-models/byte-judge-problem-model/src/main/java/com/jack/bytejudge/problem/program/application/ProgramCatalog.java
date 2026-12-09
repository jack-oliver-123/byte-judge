package com.jack.bytejudge.problem.program.application;

import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;

import java.util.List;

/**
 * Read-side entry used by the problem detail view. It exposes program metadata only: language,
 * digest, size and sanitized file name. Object paths never cross this seam.
 */
public final class ProgramCatalog {
    private final DraftProgramRepository programs;

    public ProgramCatalog(DraftProgramRepository programs) {
        this.programs = programs;
    }

    public List<DraftProgram> listByDraftId(long draftId) {
        return List.copyOf(programs.findByDraftId(draftId));
    }
}
