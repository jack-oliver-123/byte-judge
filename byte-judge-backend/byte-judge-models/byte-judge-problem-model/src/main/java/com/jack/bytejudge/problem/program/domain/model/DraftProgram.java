package com.jack.bytejudge.problem.program.domain.model;

import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;

import java.time.Instant;

/**
 * One draft's validation program for one enabled language. The body is content-addressed on the
 * protected volume, so {@code contentDigest} and {@code byteSize} are metadata and the file name is
 * display only; no filesystem path or content crosses this type.
 *
 * <p>{@link ValidationLanguage} is deliberately reused: the languages a program can be written in
 * and the languages a validation round can run are the same closed set, and a second vocabulary
 * would let the two drift apart while "the program for this language is missing" stays undecidable.
 *
 * <p>The identifier is not part of the validation content digest: deleting a program and uploading
 * the same bytes again produces a new row but the same content, and the digest must describe
 * content only. {@code updatedAt} is likewise display metadata — the editor shows when the program
 * last changed — and never participates in any comparison.
 */
public record DraftProgram(long id, long draftId, ValidationLanguage language, String contentDigest,
                           long byteSize, String fileName, Instant updatedAt) {
}
