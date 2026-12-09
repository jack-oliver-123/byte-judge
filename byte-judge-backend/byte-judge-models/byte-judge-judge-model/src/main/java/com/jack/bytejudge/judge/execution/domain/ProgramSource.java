package com.jack.bytejudge.judge.execution.domain;

import java.nio.charset.StandardCharsets;

/**
 * The validation program, already verified against its declared digest and size by the request
 * mapper. The bytes must be valid UTF-8 because {@code javac} is invoked with {@code -encoding
 * UTF-8} and the source travels to the sandbox as a JSON string.
 */
public record ProgramSource(byte[] source) {

    public ProgramSource {
        if (source == null || source.length == 0) {
            throw new IllegalArgumentException("The validation program must not be empty.");
        }
        source = source.clone();
    }

    @Override
    public byte[] source() {
        return source.clone();
    }

    /** The source as the sandbox receives it; the bytes were checked to be valid UTF-8 already. */
    public String utf8Source() {
        return new String(source, StandardCharsets.UTF_8);
    }
}
