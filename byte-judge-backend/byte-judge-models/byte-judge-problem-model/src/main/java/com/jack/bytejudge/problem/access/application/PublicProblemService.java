package com.jack.bytejudge.problem.access.application;

import com.jack.bytejudge.problem.access.application.port.PublicProblemRepository;
import com.jack.bytejudge.problem.access.application.port.PublicProblemRepository.PublishedRow;
import com.jack.bytejudge.problem.access.domain.ProblemNotAccessibleException;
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

    private final PublicProblemRepository problems;
    private final ProblemVersionRepository versions;
    private final ArtifactStore store;

    public PublicProblemService(PublicProblemRepository problems, ProblemVersionRepository versions,
                                ArtifactStore store) {
        this.problems = problems;
        this.versions = versions;
        this.store = store;
    }

    /** FR-03: keyword words are ANDed, fields are ORed; difficulty and tags are ANDed. */
    public PublicPage page(String rawKeyword, String rawDifficulty, List<String> rawTags,
                           int pageNum, int pageSize) {
        if (pageNum < 1 || pageSize != 10 && pageSize != 20 && pageSize != 50) {
            throw new DraftValidationException("Invalid pagination parameters.");
        }
        Difficulty difficulty = Difficulty.parse(rawDifficulty);
        List<String> tags = rawTags == null ? List.of() : rawTags.stream().map(String::strip).toList();
        List<String> keywords = splitKeywords(rawKeyword);
        long total = problems.count(keywords, difficulty == null ? null : difficulty.name(), tags);
        List<PublishedRow> rows = total == 0 ? List.of()
                : problems.findPage(keywords, difficulty == null ? null : difficulty.name(), tags,
                        (long) (pageNum - 1) * pageSize, pageSize);
        return new PublicPage(rows.stream().map(PublicProblemService::summary).toList(),
                total, pageNum, pageSize);
    }

    public PublicProblem detail(long problemId) {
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
        var content = snapshot.content();
        return new PublicProblem(String.valueOf(row.problemId()), row.problemNo(), version.versionNo(),
                content.title(), content.difficulty() == null ? null : content.difficulty().name(),
                content.tags(), content.statement(), content.inputDescription(),
                content.outputDescription(), content.timeLimitCpuMs(), content.timeLimitWallMs(),
                content.memoryLimitMiB(), version.language(), samples);
    }

    /** FR-05 library navigation: neighbours in the same published set, or null at a boundary. */
    public Navigation navigation(long problemId) {
        PublishedRow row = visible(problemId);
        Long previous = problems.previousProblemId(row.problemNo());
        Long next = problems.nextProblemId(row.problemNo());
        PublishedRow before = previous == null ? null : visible(previous);
        PublishedRow after = next == null ? null : visible(next);
        return new Navigation(before == null ? null : summary(before),
                after == null ? null : summary(after));
    }

    private PublishedRow visible(long problemId) {
        return problems.findVisible(problemId).orElseThrow(ProblemNotAccessibleException::new);
    }

    private static Summary summary(PublishedRow row) {
        return new Summary(String.valueOf(row.problemId()), row.problemNo(), row.versionNo(),
                row.title(), row.difficulty(), row.tags());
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

    public record Summary(String id, int problemNo, int versionNo, String title, String difficulty,
                          List<String> tags) {
    }

    public record PublicPage(List<Summary> items, long total, int pageNum, int pageSize) {
    }

    public record Sample(String kind, int caseOrder, String content) {
    }

    public record PublicProblem(String id, int problemNo, int versionNo, String title, String difficulty,
                                List<String> tags, String statement, String inputDescription,
                                String outputDescription, Integer timeLimitCpuMs,
                                Integer timeLimitWallMs, Integer memoryLimitMiB, String language,
                                List<Sample> samples) {
    }

    public record Navigation(Summary previous, Summary next) {
    }
}
