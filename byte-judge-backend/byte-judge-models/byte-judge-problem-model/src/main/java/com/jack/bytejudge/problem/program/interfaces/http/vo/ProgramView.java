package com.jack.bytejudge.problem.program.interfaces.http.vo;

import com.jack.bytejudge.problem.program.domain.model.DraftProgram;

import java.time.Instant;
import java.time.format.DateTimeFormatter;

/**
 * Program metadata inside the draft detail. It carries no identifier, no path and no content: a
 * program is addressed by its language, and the body never leaves the protected volume.
 * {@code updatedAt} is display metadata for the editor ("when did this program last change") and is
 * additive, so clients that only read the size and digest keep working.
 */
public record ProgramView(String language, String contentDigest, long byteSize, String fileName,
                          String updatedAt) {

    public static ProgramView of(DraftProgram program) {
        return new ProgramView(program.language().name(), program.contentDigest(), program.byteSize(),
                program.fileName(), utc(program.updatedAt()));
    }

    private static String utc(Instant value) {
        return value == null ? null : DateTimeFormatter.ISO_INSTANT.format(value);
    }
}
