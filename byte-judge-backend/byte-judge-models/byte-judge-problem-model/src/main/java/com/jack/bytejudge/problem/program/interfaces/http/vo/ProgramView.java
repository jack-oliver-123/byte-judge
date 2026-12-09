package com.jack.bytejudge.problem.program.interfaces.http.vo;

import com.jack.bytejudge.problem.program.domain.model.DraftProgram;

/**
 * Program metadata inside the draft detail. It carries no identifier, no path and no content: a
 * program is addressed by its language, and the body never leaves the protected volume.
 */
public record ProgramView(String language, String contentDigest, long byteSize, String fileName) {

    public static ProgramView of(DraftProgram program) {
        return new ProgramView(program.language().name(), program.contentDigest(), program.byteSize(),
                program.fileName());
    }
}
