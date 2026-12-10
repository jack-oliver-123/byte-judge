package com.jack.bytejudge.problem.publication.application.result;

import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;
import com.jack.bytejudge.problem.publication.domain.model.VersionSnapshot;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * A published version resolved for the administrator: the frozen snapshot plus the bytes it
 * references, read back from the content-addressed volume and re-verified against the snapshot's
 * digest and size.
 *
 * <p>The bytes appear here because the snapshot only stores references. Every
 * {@link ResolvedArtifact} and {@link ResolvedProgram} carries the exact content whose digest the
 * snapshot recorded, so a caller cannot mistake an empty result for "no test data": a missing or
 * altered object fails in the read path instead.
 */
public record PublishedContent(ProblemVersion version, VersionSnapshot snapshot,
                               List<ResolvedArtifact> artifacts, List<ResolvedProgram> programs) {

    public PublishedContent {
        artifacts = List.copyOf(artifacts);
        programs = List.copyOf(programs);
    }

    public DraftContent content() {
        return snapshot.content();
    }

    /** The fingerprint rebuilt from the snapshot rows; equals the published digest by contract. */
    public String rebuiltContentDigest() {
        return snapshot.rebuildContentDigest();
    }

    public record ResolvedArtifact(ArtifactKind kind, int caseOrder, int displayOrder,
                                   long artifactId, String contentDigest, long byteSize,
                                   String fileName, byte[] bytes) {

        /** The bytes as UTF-8 text; test data is text and the administrator UI edits it as text. */
        public String text() {
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    public record ResolvedProgram(ValidationLanguage language, long programId, String contentDigest,
                                  long byteSize, String fileName, byte[] bytes) {

        public String text() {
            return new String(bytes, StandardCharsets.UTF_8);
        }

        /** The same shape the publish gate and the dialect layer use for a program. */
        public DraftProgram toDraftProgram() {
            return new DraftProgram(programId, 0L, language, contentDigest, byteSize, fileName,
                    java.time.Instant.EPOCH);
        }
    }
}