package com.jack.bytejudge.problem.program.interfaces.http.vo;

import com.jack.bytejudge.problem.program.application.result.ProgramReceipt;

/** Upload/replacement receipt; {@code revision} is the draft revision the next write must use. */
public record ProgramReceiptView(String language, String contentDigest, long byteSize,
                                 String fileName, long revision) {

    public static ProgramReceiptView of(ProgramReceipt receipt) {
        return new ProgramReceiptView(receipt.language(), receipt.contentDigest(), receipt.byteSize(),
                receipt.fileName(), receipt.revision());
    }
}
