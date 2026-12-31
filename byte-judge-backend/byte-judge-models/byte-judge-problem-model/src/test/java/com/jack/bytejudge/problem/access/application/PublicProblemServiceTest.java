package com.jack.bytejudge.problem.access.application;

import com.jack.bytejudge.problem.access.application.port.PublicProblemRepository;
import com.jack.bytejudge.problem.access.application.port.PublicProblemRepository.PublishedRow;
import com.jack.bytejudge.problem.access.domain.ProblemNotAccessibleException;
import com.jack.bytejudge.problem.admin.domain.DraftValidationException;
import com.jack.bytejudge.problem.admin.domain.model.Difficulty;
import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersionStatus;
import com.jack.bytejudge.problem.publication.domain.model.SnapshotState;
import com.jack.bytejudge.problem.publication.domain.model.VersionSnapshot;
import com.jack.bytejudge.problem.validation.domain.model.ValidationContentDigest;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Public detail must come only from the served snapshot and must never resolve hidden bytes. */
class PublicProblemServiceTest {
    private static final String SAMPLE_DIGEST = "a".repeat(64);

    @Test
    void detailReturnsOnlySamplesAndPublishedLimits() {
        var versions = new FakeVersions();
        var store = new RecordingStore();
        VersionSnapshot snapshot = snapshot(DraftContent.of("Published", "statement", "in", "out",
                Difficulty.EASY, List.of("tag"), 1000, 2000, 256));
        versions.current = version(SnapshotState.CAPTURED, snapshot.contentDigest());
        versions.snapshot = snapshot;
        var problems = new FakeProblems();
        problems.visible.put(11L, row(11L, 1000));
        var service = new PublicProblemService(problems, versions, store);

        var detail = service.detail(11L, null);

        assertThat(detail.title()).isEqualTo("Published");
        assertThat(detail.versionNo()).isEqualTo(3);
        assertThat(detail.language()).isEqualTo("JAVA_21");
        assertThat(detail.samples()).extracting(PublicProblemService.Sample::kind)
                .containsExactly("SAMPLE_INPUT", "SAMPLE_OUTPUT");
        assertThat(detail.samples().getFirst().content()).isEqualTo("sample in");
        assertThat(store.readDigests).containsExactly(SAMPLE_DIGEST, SAMPLE_DIGEST);
    }

    @Test
    void detailOfLegacyVersionIsNotAccessibleAndReadsNoBytes() {
        var versions = new FakeVersions();
        var store = new RecordingStore();
        versions.current = version(SnapshotState.UNRECOVERABLE, "a".repeat(64));
        var problems = new FakeProblems();
        problems.visible.put(11L, row(11L, 1000));
        var service = new PublicProblemService(problems, versions, store);

        assertThatThrownBy(() -> service.detail(11L, null))
                .isInstanceOf(ProblemNotAccessibleException.class);
        assertThat(store.readDigests).isEmpty();
    }

    @Test
    void detailOfWithdrawnVersionIsNotAccessible() {
        var versions = new FakeVersions();
        versions.current = version(SnapshotState.CAPTURED, "a".repeat(64));
        versions.current = new ProblemVersion(500L, 11L, 3, 7L, 3L, versions.current.contentDigest(),
                "JAVA_21", "env", 9L, SnapshotState.CAPTURED,
                ProblemVersionStatus.WITHDRAWN, 1L, Instant.EPOCH, 2L, Instant.EPOCH);
        var problems = new FakeProblems();
        problems.visible.put(11L, row(11L, 1000));
        var service = new PublicProblemService(problems, versions, new RecordingStore());

        assertThatThrownBy(() -> service.detail(11L, null))
                .isInstanceOf(ProblemNotAccessibleException.class);
    }

    @Test
    void navigationReturnsNeighboursOrNullAtBoundaries() {
        var problems = new FakeProblems();
        problems.visible.put(11L, row(11L, 1000));
        problems.visible.put(12L, row(12L, 1001));
        problems.previous.put(1000L, null);
        problems.next.put(1000L, 12L);
        var service = new PublicProblemService(problems, new FakeVersions(), new RecordingStore());

        var navigation = service.navigation(11L, null);

        assertThat(navigation.previous()).isNull();
        assertThat(navigation.next().problemNo()).isEqualTo(1001);
    }

    @Test
    void invalidPaginationIsRejected() {
        var service = new PublicProblemService(new FakeProblems(), new FakeVersions(), new RecordingStore());
        assertThatThrownBy(() -> service.page(null, null, List.of(), 0, 20))
                .isInstanceOf(DraftValidationException.class);
        assertThatThrownBy(() -> service.page(null, null, List.of(), 1, 21))
                .isInstanceOf(DraftValidationException.class);
    }

    private static ProblemVersion version(SnapshotState state, String digest) {
        return new ProblemVersion(500L, 11L, 3, 7L, 3L, digest, "JAVA_21", "env", 9L, state,
                ProblemVersionStatus.PUBLISHED, 1L, Instant.EPOCH, null, null);
    }

    private static VersionSnapshot snapshot(DraftContent content) {
        var artifacts = List.of(
                new VersionSnapshot.SnapshotArtifact(1L, ArtifactKind.SAMPLE_INPUT, 1, 1,
                        SAMPLE_DIGEST, 9L, "in.txt"),
                new VersionSnapshot.SnapshotArtifact(2L, ArtifactKind.SAMPLE_OUTPUT, 1, 1,
                        SAMPLE_DIGEST, 9L, "out.txt"),
                new VersionSnapshot.SnapshotArtifact(3L, ArtifactKind.HIDDEN_INPUT, 1, 1,
                        "hidden", 9L, "secret.txt"));
        var programs = List.of(new VersionSnapshot.SnapshotProgram(4L, ValidationLanguage.JAVA_21,
                "program", 9L, "Main.java"));
        // The constructor sorts artifacts canonically; derive the digest from that exact order.
        var sorted = new java.util.ArrayList<>(artifacts);
        sorted.sort(java.util.Comparator
                .comparing((VersionSnapshot.SnapshotArtifact a) -> a.kind().name())
                .thenComparingInt(VersionSnapshot.SnapshotArtifact::caseOrder)
                .thenComparingInt(VersionSnapshot.SnapshotArtifact::displayOrder)
                .thenComparingLong(VersionSnapshot.SnapshotArtifact::artifactId));
        String digest = ValidationContentDigest.compute(content,
                sorted.stream().map(VersionSnapshot.SnapshotArtifact::toManifest).toList(),
                programs.stream().map(VersionSnapshot.SnapshotProgram::toDraftProgram).toList(),
                "JAVA_21", "env");
        return new VersionSnapshot(500L, 11L, 7L, 3L, content, "JAVA_21", "env", digest,
                artifacts, programs);
    }

    private static PublishedRow row(long id, int problemNo) {
        return new PublishedRow(id, 900L + id, problemNo, 1, "Title", "EASY", List.of("tag"));
    }

    private static final class FakeProblems implements PublicProblemRepository {
        final Map<Long, PublishedRow> visible = new HashMap<>();
        final Map<Long, Long> previous = new HashMap<>();
        final Map<Long, Long> next = new HashMap<>();

        @Override
        public List<PublishedRow> findPage(List<String> keywords, String difficulty, List<String> tags,
                                           long offset, int limit) {
            return findAll(keywords, difficulty, tags);
        }

        @Override
        public List<PublishedRow> findAll(List<String> keywords, String difficulty, List<String> tags) {
            return visible.values().stream()
                    .sorted(java.util.Comparator.comparingInt(PublishedRow::problemNo)).toList();
        }

        @Override
        public long count(List<String> keywords, String difficulty, List<String> tags) {
            return visible.size();
        }

        @Override
        public Optional<PublishedRow> findVisible(long problemId) {
            return Optional.ofNullable(visible.get(problemId));
        }

        @Override
        public Long previousProblemId(long problemNo) {
            return previous.get(problemNo);
        }

        @Override
        public Long nextProblemId(long problemNo) {
            return next.get(problemNo);
        }
    }

    private static final class FakeVersions implements ProblemVersionRepository {
        ProblemVersion current;
        VersionSnapshot snapshot;

        @Override
        public Optional<ProblemVersion> findCurrent(long problemId) {
            return Optional.ofNullable(current);
        }

        @Override
        public Optional<VersionSnapshot> findSnapshot(long versionId) {
            return Optional.ofNullable(snapshot);
        }

        @Override public Optional<ProblemVersion> findLatestWithdrawn(long id) { return Optional.empty(); }
        @Override public int nextVersionNo(long id) { return 1; }
        @Override public long insert(NewProblemVersion v) { return 0; }
        @Override public boolean markWithdrawn(long id, long by, Instant at) { return false; }
        @Override public boolean attachPublishedVersion(long id, long versionId, Instant at) { return false; }
        @Override public boolean detachPublishedVersion(long id, long versionId, Instant at) { return false; }
        @Override public Optional<ProblemVersion> findByProblemAndVersionNo(long id, int no) { return Optional.empty(); }
        @Override public Optional<ProblemVersion> findById(long id) { return Optional.empty(); }
        @Override public void insertSnapshot(VersionSnapshot snapshot) { }
    }

    private static final class RecordingStore implements ArtifactStore {
        final List<String> readDigests = new ArrayList<>();

        @Override
        public byte[] read(String digest, long expected) {
            readDigests.add(digest);
            return "sample in".getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public StoredArtifact store(java.io.InputStream content) {
            throw new UnsupportedOperationException();
        }
    }
}
