package com.jack.bytejudge.problem.artifact.application.port;

import com.jack.bytejudge.problem.artifact.domain.ArtifactStorageException;
import com.jack.bytejudge.problem.artifact.domain.InvalidArtifactException;

import java.io.InputStream;

/**
 * Stores artifact bytes on the protected volume. Implementations stream with a hard bound, accept
 * zero-byte content (FR-12 permits an empty input or expected output), address objects by their
 * SHA-256 digest and publish with an atomic move.
 */
public interface ArtifactStore {

    /**
     * Stores the stream and returns its verified identity. The caller owns the input stream.
     *
     * @throws InvalidArtifactException when the content exceeds the configured bound
     * @throws ArtifactStorageException when the volume fails or a pre-existing object does not
     *                                  match its digest/size
     */
    StoredArtifact store(InputStream content);

    /**
     * Reads back the exact bytes stored under {@code contentDigest} and verifies both the size and the
     * digest before returning them. Reading is used by the validation executor, which must never hand
     * the sandbox content it cannot identify: a missing object, a size mismatch or a digest mismatch
     * fails here instead of being treated as empty content.
     *
     * @throws ArtifactStorageException when the object is missing, unreadable, or does not match the
     *                                  requested digest and size
     */
    byte[] read(String contentDigest, long expectedByteSize);

    record StoredArtifact(String contentDigest, long byteSize) {
    }
}
