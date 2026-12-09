package com.jack.bytejudge.problem.program.application.result;

/**
 * Receipt of an accepted upload, replacement or deletion: the stored identity of the program plus
 * the draft revision the caller must use for its next write. Identifiers are absent because a program is
 * addressed by its language, and no path is ever returned.
 */
public record ProgramReceipt(String language, String contentDigest, long byteSize, String fileName,
                             long revision) {
}
