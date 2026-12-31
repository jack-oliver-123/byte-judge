package com.jack.bytejudge.problem.access.application;

import com.jack.bytejudge.problem.access.application.port.PracticeStatusProvider;
import com.jack.bytejudge.problem.access.application.port.PublicProblemRepository;
import com.jack.bytejudge.problem.access.application.port.PublicProblemRepository.PublishedRow;
import com.jack.bytejudge.problem.access.domain.ProblemNotAccessibleException;
import com.jack.bytejudge.problem.access.domain.PracticeStatusUnavailableException;
import com.jack.bytejudge.problem.admin.domain.DraftValidationException;
import com.jack.bytejudge.problem.admin.domain.model.Difficulty;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactFamily;
import com.jack.bytejudge.problem.publication.application.port.ProblemVersionRepository;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;
import com.jack.bytejudge.problem.publication.domain.model.VersionSnapshot;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * C-side projection built only from the published snapshot. It deliberately does not use the
 * administrator's {@code readServed}: that resolves every artifact and program, including hidden
 * data, while a public reader must never even load those bytes.
 */
public class PublicProblemService {
    private static final int PAGE_SIZES[] = {10, 20, 50};
    private static final java.util.Set<String> PRACTICE_STATUSES =
            java.util.Set.of("UNTRIED", "ATTEMPTED", "PASSED");

    private final PublicProblemRepository problems;
    private final ProblemVersionRepository versions;
    private final ArtifactStore store;
    private final PracticeStatusProvider statuses;

    public PublicProblemService(PublicProblemRepository problems, ProblemVersionRepository versions,
                                ArtifactStore store) {
        this(problems, versions, store, null);
    }

    public PublicProblemService(PublicProblemRepository problems, ProblemVersionRepository versions,
                                ArtifactStore store, PracticeStatusProvider statuses) {
        this.problems = problems;
        this.versions = versions;
        this.store = store;
        this.statuses = statuses;
    }

    /** FR-03: keyword words are ANDed, fields are ORed; difficulty and tags are ANDed. */
    public PublicPage page(String rawKeyword, String rawDifficulty, List<String> rawTags,
                           int pageNum, int pageSize) {
        return page(rawKeyword, rawDifficulty, rawTags, null, null, pageNum, pageSize);
    }

    /** FR-03: personal status is available only to an authenticated owner and never to guests. */
    public PublicPage page(String rawKeyword, String rawDifficulty, List<String> rawTags,
                           String rawPracticeStatus, Long userId, int pageNum, int pageSize) {
        if (pageNum < 1 || pageSize != 10 && pageSize != 20 && pageSize != 50) {
            throw new DraftValidationException("Invalid pagination parameters.");
        }
        if (rawPracticeStatus != null && !rawPracticeStatus.isBlank()
                && (userId == null || !PRACTICE_STATUSES.contains(rawPracticeStatus))) {
            throw new DraftValidationException("Invalid practice status filter.");
        }
        Difficulty difficulty = Difficulty.parse(rawDifficulty);
        List<String> tags = rawTags == null ? List.of() : rawTags.stream().map(String::strip).toList();
        List<String> keywords = splitKeywords(rawKeyword);
        String difficultyName = difficulty == null ? null : difficulty.name();
        if (rawPracticeStatus != null && !rawPracticeStatus.isBlank()) {
            List<PublishedRow> visible = problems.findAll(keywords, difficultyName, tags);
            java.util.Set<Long> matching = statuses == null ? null
                    : statuses.matchingIds(userId, rawPracticeStatus,
                            visible.stream().map(PublishedRow::problemId).toList());
            if (matching == null) {
                throw new PracticeStatusUnavailableException();
            }
            List<PublishedRow> filtered = visible.stream()
                    .filter(row -> matching.contains(row.problemId())).toList();
            int total = filtered.size();
            int start = Math.min((pageNum - 1) * pageSize, total);
            int end = Math.min(start + pageSize, total);
            return new PublicPage(filtered.subList(start, end).stream()
                    .map(row -> summary(row, userId)).toList(), total, pageNum, pageSize);
        }
        int total = (int) Math.min(Integer.MAX_VALUE, problems.count(keywords, difficultyName, tags));
        List<PublishedRow> rows = total == 0 ? List.of()
                : problems.findPage(keywords, difficultyName, tags,
                        (long) (pageNum - 1) * pageSize, pageSize);
        return new PublicPage(rows.stream().map(row -> summary(row, userId)).toList(),
                total, pageNum, pageSize);
    }

    public PublicProblem detail(long problemId, Long userId) {
        PublishedRow row = visible(problemId);
        ProblemVersion version = versions.findCurrent(problemId)
                .filter(ProblemVersion::isServed)
                .orElseThrow(ProblemNotAccessibleException::new);
        if (!version.isContentReadable()) {
            throw new ProblemNotAccessibleException();
        }
        VersionSnapshot snapshot = versions.findSnapshot(version.id())
                .orElseThrow(ProblemNotAccessibleException::new);
        // A snapshot that cannot rebuild its published digest is not trustworthy content.
        if (!snapshot.rebuildContentDigest().equals(version.contentDigest())) {
            throw new ProblemNotAccessibleException();
        }
        List<Sample> samples = sampleContent(snapshot);
        var content = snapshot.content();
        return new PublicProblem(String.valueOf(row.problemId()), String.valueOf(version.id()),
                row.problemNo(), version.versionNo(),
                content.title(), content.difficulty() == null ? null : content.difficulty().name(),
                content.tags(), content.statement(), content.inputDescription(),
                content.outputDescription(), content.timeLimitCpuMs(), content.timeLimitWallMs(),
                content.memoryLimitMiB(), version.language(), samples,
                practiceStatus(userId, problemId));
    }

    /** FR-04: frozen public statement of one verified historical version, served or withdrawn. */
    public HistoricalProblem historical(long problemId, long versionId) {
        ProblemVersion version = versions.findById(versionId)
                .filter(v -> v.problemId() == problemId)
                .filter(ProblemVersion::isContentReadable)
                .orElseThrow(ProblemNotAccessibleException::new);
        VersionSnapshot snapshot = versions.findSnapshot(versionId)
                .orElseThrow(ProblemNotAccessibleException::new);
        if (!snapshot.rebuildContentDigest().equals(version.contentDigest())) {
            throw new ProblemNotAccessibleException();
        }
        List<Sample> samples = sampleContent(snapshot);
        var content = snapshot.content();
        return new HistoricalProblem(version.id(), version.versionNo(), content.title(),
                content.difficulty() == null ? null : content.difficulty().name(), content.tags(),
                content.statement(), content.inputDescription(), content.outputDescription(),
                content.timeLimitCpuMs(), content.timeLimitWallMs(), content.memoryLimitMiB(),
                version.language(), samples);
    }

    private List<Sample> sampleContent(VersionSnapshot snapshot) {
        List<Sample> samples = new ArrayList<>();
        for (VersionSnapshot.SnapshotArtifact artifact : snapshot.artifacts()) {
            if (artifact.kind().family() != ArtifactFamily.SAMPLE) {
                continue;
            }
            String text = new String(store.read(artifact.contentDigest(), artifact.byteSize()),
                    StandardCharsets.UTF_8);
            samples.add(new Sample(artifact.kind().name(), artifact.caseOrder(), text));
        }
        samples.sort(java.util.Comparator.comparing(Sample::caseOrder).thenComparing(Sample::kind));
        return samples;
    }

    private String practiceStatus(Long userId, long problemId) {
        if (userId == null) {
            return null;
        }
        String status = statuses == null ? null : statuses.status(userId, problemId);
        if (status == null || !PRACTICE_STATUSES.contains(status)) {
            throw new PracticeStatusUnavailableException();
        }
        return status;
    }

    /** FR-05 library navigation: neighbours in the same published set, or null at a boundary. */
    public Navigation navigation(long problemId, Long userId) {
        PublishedRow row = visible(problemId);
        Long previous = problems.previousProblemId(row.problemNo());
        Long next = problems.nextProblemId(row.problemNo());
        PublishedRow before = previous == null ? null : visible(previous);
        PublishedRow after = next == null ? null : visible(next);
        return new Navigation(before == null ? null : summary(before, userId),
                after == null ? null : summary(after, userId));
    }

    private PublishedRow visible(long problemId) {
        return problems.findVisible(problemId).orElseThrow(ProblemNotAccessibleException::new);
    }

    private Summary summary(PublishedRow row, Long userId) {
        return new Summary(String.valueOf(row.problemId()), String.valueOf(row.versionId()),
                row.problemNo(), row.versionNo(),
                row.title(), row.difficulty(), row.tags(), practiceStatus(userId, row.problemId()));
    }

    private static List<String> splitKeywords(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(raw.strip().split("\\s+"))
                .map(word -> escapeLike(word))
                .filter(word -> !word.isEmpty())
                .toList();
    }

    private static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    public record Summary(String id, String versionId, int problemNo, int versionNo, String title,
                          String difficulty, List<String> tags,
                          @com.fasterxml.jackson.annotation.JsonInclude(
                                  com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                          String practiceStatus) {
    }

    public record PublicPage(List<Summary> items, int total, int pageNum, int pageSize) {
    }

    public record Sample(String kind, int caseOrder, String content) {
    }

    public record PublicProblem(String id, String versionId, int problemNo, int versionNo, String title, String difficulty,
                                List<String> tags, String statement, String inputDescription,
                                String outputDescription, Integer timeLimitCpuMs,
                                Integer timeLimitWallMs, Integer memoryLimitMiB, String language,
                                List<Sample> samples,
                                @com.fasterxml.jackson.annotation.JsonInclude(
                                        com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                                String practiceStatus) {
    }

    public record HistoricalProblem(long versionId, int versionNo, String title, String difficulty,
                                    List<String> tags, String statement, String inputDescription,
                                    String outputDescription, Integer timeLimitCpuMs,
                                    Integer timeLimitWallMs, Integer memoryLimitMiB, String language,
                                    List<Sample> samples) {
    }

    public record Navigation(Summary previous, Summary next) {
    }
}
