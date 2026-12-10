package com.jack.bytejudge.problem.executionmaterial.application;

import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;
import com.jack.bytejudge.problem.publication.domain.model.VersionSnapshot;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Freezes one served version into the material the judge needs. It reads only the immutable
 * snapshot and the content-addressed volume; the live draft is never consulted.
 */
public final class ExecutionMaterialService {
    private final ProblemVersionRepository versions;
    private final ArtifactStore store;

    public ExecutionMaterialService(ProblemVersionRepository versions, ArtifactStore store) {
        this.versions = versions;
        this.store = store;
    }

    public Material read(long problemId) {
        ProblemVersion version = versions.findCurrent(problemId)
                .filter(ProblemVersion::isServed)
                .filter(ProblemVersion::isContentReadable)
                .orElseThrow(() -> new MaterialUnavailableException());
        VersionSnapshot snapshot = versions.findSnapshot(version.id())
                .orElseThrow(MaterialUnavailableException::new);
        if (!snapshot.rebuildContentDigest().equals(version.contentDigest())) {
            throw new MaterialUnavailableException();
        }
        // Pair each input artifact with its output of the same family and case order. A group
        // missing either half is not executable: fail closed rather than compare against empty data.
        List<Point> points = new ArrayList<>();
        for (VersionSnapshot.SnapshotArtifact input : snapshot.artifacts()) {
            if (!input.kind().name().endsWith("_INPUT")) {
                continue;
            }
            ArtifactKind outputKind = input.kind() == ArtifactKind.SAMPLE_INPUT
                    ? ArtifactKind.SAMPLE_OUTPUT : ArtifactKind.HIDDEN_OUTPUT;
            VersionSnapshot.SnapshotArtifact output = snapshot.artifacts().stream()
                    .filter(a -> a.kind() == outputKind && a.caseOrder() == input.caseOrder())
                    .findFirst().orElseThrow(MaterialUnavailableException::new);
            byte[] inputBytes = store.read(input.contentDigest(), input.byteSize());
            byte[] outputBytes = store.read(output.contentDigest(), output.byteSize());
            points.add(new Point(input.kind().family().name(), input.caseOrder(),
                    Base64.getEncoder().encodeToString(inputBytes),
                    Base64.getEncoder().encodeToString(outputBytes),
                    input.contentDigest(), output.contentDigest()));
        }
        if (points.isEmpty()) {
            throw new MaterialUnavailableException();
        }
        var programPoint = snapshot.programs().stream()
                .filter(p -> "JAVA_21".equals(p.language().name()))
                .findFirst().orElseThrow(MaterialUnavailableException::new);
        String program = Base64.getEncoder().encodeToString(
                store.read(programPoint.contentDigest(), programPoint.byteSize()));
        var content = snapshot.content();
        return new Material(version.id(), version.versionNo(), version.contentDigest(),
                version.language(), version.environmentId(), content.timeLimitCpuMs(),
                content.timeLimitWallMs(), content.memoryLimitMiB(), programPoint.contentDigest(),
                programPoint.byteSize(), program, points);
    }

    /** The material is internal: it includes hidden points and the validation program. */
    public record Material(long versionId, int versionNo, String contentDigest, String language,
                           String environmentId, Integer cpuTimeMs, Integer wallTimeMs,
                           Integer memoryMiB, String programDigest, long programByteSize,
                           String programBase64, List<Point> points) {
    }

    /** One executable point: the input, its paired expected output, and both frozen digests. */
    public record Point(String family, int caseOrder, String inputBase64, String expectedOutputBase64,
                        String inputDigest, String expectedOutputDigest) {
    }

    public static final class MaterialUnavailableException extends RuntimeException {
        public MaterialUnavailableException() {
            super("Execution material is not available.", null, false, false);
        }
    }
}
