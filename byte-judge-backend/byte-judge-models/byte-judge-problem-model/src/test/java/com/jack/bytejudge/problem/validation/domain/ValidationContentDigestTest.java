package com.jack.bytejudge.problem.validation.domain;

import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.admin.domain.model.Difficulty;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.validation.domain.model.ValidationContentDigest;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidationContentDigestTest {
    private static final String DIGEST_A = "a".repeat(64);
    private static final String DIGEST_B = "b".repeat(64);

    private static DraftProgram program(String digest, long byteSize) {
        return new DraftProgram(31, 22, ValidationLanguage.JAVA_21, digest, byteSize,
                "Validation.java", null);
    }

    private static DraftContent content(String title) {
        return DraftContent.of(title, "statement", null, null, Difficulty.EASY,
                List.of("tag"), 1000, 2000, 256);
    }

    @Test
    void sameContentWithDifferentArtifactConstructionOrderHasSameDigest() {
        ArtifactManifest first = new ArtifactManifest(1, DIGEST_A, 10, "in.txt",
                ArtifactKind.SAMPLE_INPUT, 1, 0);
        ArtifactManifest second = new ArtifactManifest(2, DIGEST_B, 20, "out.txt",
                ArtifactKind.SAMPLE_OUTPUT, 1, 0);
        String one = ValidationContentDigest.compute(content("t"), List.of(first, second),
                List.of(program(DIGEST_A, 30)), "JAVA_21", "java-21-local");
        String two = ValidationContentDigest.compute(content("t"), List.of(second, first),
                List.of(program(DIGEST_A, 30)), "JAVA_21", "java-21-local");

        assertThat(one).isEqualTo(two).hasSize(64).matches("[0-9a-f]{64}");
    }

    @Test
    void emptyFieldAndMissingFieldAreDifferentDigests() {
        DraftContent withNull = DraftContent.titleOnly("t");
        DraftContent withEmpty = DraftContent.of("t", "", null, null, null, List.of(),
                null, null, null);

        assertThat(ValidationContentDigest.compute(withNull, List.of(), List.of(), "JAVA_21", "env"))
                .isNotEqualTo(ValidationContentDigest.compute(withEmpty, List.of(), List.of(),
                        "JAVA_21", "env"));
    }

    @Test
    void anyArtifactDigestChangeChangesTheOverallDigest() {
        ArtifactManifest original = new ArtifactManifest(1, DIGEST_A, 10, "in.txt",
                ArtifactKind.SAMPLE_INPUT, 1, 0);
        ArtifactManifest changed = new ArtifactManifest(1, DIGEST_B, 10, "in.txt",
                ArtifactKind.SAMPLE_INPUT, 1, 0);

        assertThat(ValidationContentDigest.compute(content("t"), List.of(original), List.of(),
                "JAVA_21", "env"))
                .isNotEqualTo(ValidationContentDigest.compute(content("t"), List.of(changed),
                        List.of(), "JAVA_21", "env"));
    }

    @Test
    void replacingTheProgramChangesTheOverallDigest() {
        String replaced = ValidationContentDigest.compute(content("t"), List.of(),
                List.of(program(DIGEST_A, 30)), "JAVA_21", "env");
        String replacedAgain = ValidationContentDigest.compute(content("t"), List.of(),
                List.of(program(DIGEST_B, 30)), "JAVA_21", "env");
        String resized = ValidationContentDigest.compute(content("t"), List.of(),
                List.of(program(DIGEST_A, 31)), "JAVA_21", "env");

        assertThat(replaced).isNotEqualTo(replacedAgain);
        assertThat(replaced).isNotEqualTo(resized);
    }

    @Test
    void removingTheProgramChangesTheOverallDigest() {
        assertThat(ValidationContentDigest.compute(content("t"), List.of(), List.of(),
                "JAVA_21", "env"))
                .isNotEqualTo(ValidationContentDigest.compute(content("t"), List.of(),
                        List.of(program(DIGEST_A, 30)), "JAVA_21", "env"));
    }

    @Test
    void theProgramsRowIdentifierAndFileNameAreDisplayMetadataOnly() {
        DraftProgram original = program(DIGEST_A, 30);
        DraftProgram renamed = new DraftProgram(77, 22, ValidationLanguage.JAVA_21, DIGEST_A, 30,
                "renamed.java", java.time.Instant.parse("2026-12-09T10:00:00Z"));

        assertThat(ValidationContentDigest.compute(content("t"), List.of(), List.of(original),
                "JAVA_21", "env"))
                .isEqualTo(ValidationContentDigest.compute(content("t"), List.of(),
                        List.of(renamed), "JAVA_21", "env"));
    }

    @Test
    void unknownInputIsNeverTreatedAsAnEmptyList() {
        assertThatThrownBy(() -> ValidationContentDigest.compute(null, List.of(), List.of(),
                "JAVA_21", "env"))
                .isInstanceOf(ValidationContentDigest.UnknownContentException.class);
        assertThatThrownBy(() -> ValidationContentDigest.compute(content("t"), null, List.of(),
                "JAVA_21", "env"))
                .isInstanceOf(ValidationContentDigest.UnknownContentException.class);
        assertThatThrownBy(() -> ValidationContentDigest.compute(content("t"), List.of(), null,
                "JAVA_21", "env"))
                .isInstanceOf(ValidationContentDigest.UnknownContentException.class);
    }
}
