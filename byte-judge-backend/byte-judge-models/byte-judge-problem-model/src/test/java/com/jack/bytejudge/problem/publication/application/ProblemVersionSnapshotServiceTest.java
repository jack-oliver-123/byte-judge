package com.jack.bytejudge.problem.publication.application;

import com.jack.bytejudge.problem.admin.domain.model.Difficulty;
import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.domain.ArtifactStorageException;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.publication.PublicationFixture;
import com.jack.bytejudge.problem.publication.PublicationFixture.FakeDrafts;
import com.jack.bytejudge.problem.publication.PublicationFixture.FakeManifests;
import com.jack.bytejudge.problem.publication.PublicationFixture.FakePrograms;
import com.jack.bytejudge.problem.publication.PublicationFixture.FakeRounds;
import com.jack.bytejudge.problem.publication.PublicationFixture.FakeVersions;
import com.jack.bytejudge.problem.publication.application.command.PublishProblemCommand;
import com.jack.bytejudge.problem.publication.application.result.PublishedContent;
import com.jack.bytejudge.problem.publication.domain.UnreadableVersionException;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;
import com.jack.bytejudge.problem.publication.domain.model.SnapshotState;
import com.jack.bytejudge.problem.publication.domain.model.VersionSnapshot;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.jack.bytejudge.problem.publication.PublicationFixture.ACTOR;
import static com.jack.bytejudge.problem.publication.PublicationFixture.ENV;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The FR-11 read path: a published version must keep serving the content it was proven against
 * after the draft has been edited again.
 *
 * <p>The central test is {@link #anOldVersionStillReadsTheContentItWasPublishedWith()}: publish,
 * then change the statement, the test data and the validation program, then read the old version
 * back. It must return the published content and the published digest. If the read path is ever
 * changed to consult the live draft, that test goes red — which is the whole point of it.
 */
class ProblemVersionSnapshotServiceTest {
    private final PublicationFixture fixture = new PublicationFixture();
    private final FakeDrafts drafts = fixture.drafts;
    private final FakeManifests manifests = fixture.manifests;
    private final FakePrograms programs = fixture.programs;
    private final FakeRounds rounds = fixture.rounds;
    private final FakeVersions versions = fixture.versions;
    private final FakeStore store = new FakeStore();
    private final ProblemPublicationService publication = fixture.service();
    private final ProblemVersionSnapshotService snapshots =
            new ProblemVersionSnapshotService(versions, manifests, programs, store);

    /**
     * Seed the volume with the bytes the fixture's rows describe, and give each test point a
     * distinct digest so "the same bytes came back" is a real comparison rather than four copies of
     * one object. Runs for every test because a readable version must always have readable bytes.
     */
    @org.junit.jupiter.api.BeforeEach
    void seedVolume() {
        for (int index = 0; index < manifests.liveByDraft.size(); index++) {
            ArtifactManifest artifact = manifests.liveByDraft.get(index);
            String text = "case-" + artifact.id();
            manifests.liveByDraft.set(index, new ArtifactManifest(artifact.id(), digestOf(text),
                    text.length(), artifact.fileName(), artifact.kind(), artifact.caseOrder(),
                    artifact.displayOrder()));
            store.put(text);
        }
        store.put("the validation PROGRAM");
        DraftProgram program = programs.live.getFirst();
        programs.live.set(0, new DraftProgram(program.id(), program.draftId(), program.language(),
                digestOf("the validation PROGRAM"), "the validation PROGRAM".length(),
                program.fileName(), program.updatedAt()));
    }

    @Test
    void anOldVersionStillReadsTheContentItWasPublishedWith() {
        // Publish V1 and remember exactly what it said.
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        String publishedDigest = fixture.digest();
        DraftContent publishedContent = drafts.content;
        String publishedProgramBytes = store.text(programs.live.getFirst().contentDigest());

        publication.publish(new PublishProblemCommand(11L, drafts.revision, "JAVA_21", ENV, ACTOR,
                "req-1"));

        // Now the administrator keeps editing: new statement, new test data, new program. Every one
        // of these is a thing that previously made the old version unreadable.
        drafts.revision = 4L;
        drafts.content = DraftContent.of("Two Sum (edited)", "a completely different statement",
                "new input", "new output", Difficulty.HARD, List.of("edited"), 2000, 4000, 512);
        ArtifactManifest replacedArtifact = new ArtifactManifest(1L, digestOf("changed input"),
                13L, "input.txt", ArtifactKind.SAMPLE_INPUT, 1, 0);
        manifests.liveByDraft.set(0, replacedArtifact);
        store.put(replacedArtifact.contentDigest(), "changed input");
        programs.live.set(0, new DraftProgram(31L, 22L, ValidationLanguage.JAVA_21,
                digestOf("changed program"), 15L, "Validation.java", PublicationFixture.NOW));
        store.put(digestOf("changed program"), "changed program");

        // The draft now describes something else entirely...
        assertThat(fixture.digest()).isNotEqualTo(publishedDigest);

        // ...but version 1 still serves what it was published with.
        PublishedContent served = snapshots.readServed(11L);

        assertThat(served.version().versionNo()).isEqualTo(1);
        assertThat(served.content()).isEqualTo(publishedContent);
        assertThat(served.content().statement()).isEqualTo("statement");
        assertThat(served.content().difficulty()).isEqualTo(Difficulty.EASY);
        assertThat(served.content().tags()).containsExactly("tag");
        // The stored fingerprint equals both what was published and what the snapshot rebuilds.
        assertThat(served.version().contentDigest()).isEqualTo(publishedDigest);
        assertThat(served.rebuiltContentDigest()).isEqualTo(publishedDigest);

        // The referenced bytes came back as they were, not as the draft has them now. The first
        // entry is a HIDDEN_INPUT after the canonical sort, so match by artifact id instead.
        assertThat(served.artifacts()).hasSize(4);
        PublishedContent.ResolvedArtifact replaced = served.artifacts().stream()
                .filter(artifact -> artifact.artifactId() == 1L)
                .findFirst()
                .orElseThrow();
        assertThat(replaced.text()).isEqualTo("case-1");
        assertThat(replaced.text()).isNotEqualTo("changed input");
        assertThat(replaced.contentDigest()).isNotEqualTo(replacedArtifact.contentDigest());
        assertThat(served.programs()).hasSize(1);
        assertThat(served.programs().getFirst().text()).isEqualTo(publishedProgramBytes);
        assertThat(served.programs().getFirst().text()).isNotEqualTo("changed program");
    }

    @Test
    void theSnapshotIsWrittenOnceInThePublishTransactionAndNotRepeated() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);

        publication.publish(new PublishProblemCommand(11L, drafts.revision, "JAVA_21", ENV, ACTOR,
                "req-1"));
        assertThat(versions.snapshotWrites).isEqualTo(1);
        assertThat(versions.snapshots).hasSize(1);

        // The same publication again is idempotent and must not write a second snapshot.
        publication.publish(new PublishProblemCommand(11L, drafts.revision, "JAVA_21", ENV, ACTOR,
                "req-2"));
        assertThat(versions.snapshotWrites).isEqualTo(1);
        assertThat(versions.snapshots).hasSize(1);
    }

    @Test
    void theSnapshotCarriesEveryFieldTheFingerprintCovers() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        publication.publish(new PublishProblemCommand(11L, drafts.revision, "JAVA_21", ENV, ACTOR,
                "req-1"));

        VersionSnapshot snapshot = versions.snapshots.values().iterator().next();
        assertThat(snapshot.content().title()).isEqualTo("Two Sum");
        assertThat(snapshot.content().timeLimitCpuMs()).isEqualTo(1000);
        assertThat(snapshot.content().timeLimitWallMs()).isEqualTo(2000);
        assertThat(snapshot.content().memoryLimitMiB()).isEqualTo(256);
        assertThat(snapshot.language()).isEqualTo("JAVA_21");
        assertThat(snapshot.environmentId()).isEqualTo(ENV);
        assertThat(snapshot.draftRevision()).isEqualTo(3L);
        assertThat(snapshot.artifacts()).hasSize(4);
        // (kind, caseOrder, displayOrder) order, i.e. the order the fingerprint hashes in.
        assertThat(snapshot.artifacts()).extracting(VersionSnapshot.SnapshotArtifact::kind)
                .containsExactly(ArtifactKind.HIDDEN_INPUT, ArtifactKind.HIDDEN_OUTPUT,
                        ArtifactKind.SAMPLE_INPUT, ArtifactKind.SAMPLE_OUTPUT);
        assertThat(snapshot.programs()).hasSize(1);
        // The digest rebuilds to exactly the published value, so no field was dropped.
        assertThat(snapshot.rebuildContentDigest()).isEqualTo(snapshot.contentDigest());
    }

    @Test
    void aLegacyVersionIsRefusedInsteadOfReconstructedFromTheDraft() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        publication.publish(new PublishProblemCommand(11L, drafts.revision, "JAVA_21", ENV, ACTOR,
                "req-1"));

        // Simulate a pre-V9 row: the version exists but has no snapshot.
        ProblemVersion captured = versions.rows.getFirst();
        versions.rows.set(0, new ProblemVersion(captured.id(), captured.problemId(),
                captured.versionNo(), captured.draftId(), captured.draftRevision(),
                captured.contentDigest(), captured.language(), captured.environmentId(),
                captured.validationRoundId(), SnapshotState.UNRECOVERABLE,
                captured.status(), captured.publishedById(), captured.publishedAt(), null, null));
        versions.snapshots.clear();

        assertThatThrownBy(() -> snapshots.readServed(11L))
                .isInstanceOfSatisfying(UnreadableVersionException.class, failure -> {
                    assertThat(failure.reason())
                            .isEqualTo(UnreadableVersionException.Reason.LEGACY_UNRECOVERABLE);
                    assertThat(failure.versionId()).isEqualTo(captured.id());
                });
    }

    @Test
    void aSnapshotThatNoLongerRebuildsTheDigestIsRefused() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        publication.publish(new PublishProblemCommand(11L, drafts.revision, "JAVA_21", ENV, ACTOR,
                "req-1"));

        // Corrupt one frozen row: the snapshot no longer describes the published content.
        ProblemVersion version = versions.rows.getFirst();
        VersionSnapshot good = versions.snapshots.get(version.id());
        VersionSnapshot tampered = new VersionSnapshot(good.versionId(), good.problemId(),
                good.draftId(), good.draftRevision(),
                DraftContent.of("Two Sum", "a tampered statement", "input", "output",
                        Difficulty.EASY, List.of("tag"), 1000, 2000, 256),
                good.language(), good.environmentId(), good.contentDigest(), good.artifacts(),
                good.programs());
        versions.snapshots.put(version.id(), tampered);

        assertThatThrownBy(() -> snapshots.readServed(11L))
                .isInstanceOfSatisfying(UnreadableVersionException.class, failure ->
                        assertThat(failure.reason())
                                .isEqualTo(UnreadableVersionException.Reason.DIGEST_MISMATCH));
    }

    @Test
    void aCapturedVersionWhoseSnapshotIsMissingIsRefusedWithItsOwnReason() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        publication.publish(new PublishProblemCommand(11L, drafts.revision, "JAVA_21", ENV, ACTOR,
                "req-1"));
        versions.snapshots.clear();

        assertThatThrownBy(() -> snapshots.readServed(11L))
                .isInstanceOfSatisfying(UnreadableVersionException.class, failure ->
                        assertThat(failure.reason())
                                .isEqualTo(UnreadableVersionException.Reason.SNAPSHOT_MISSING));
    }

    @Test
    void alteredBytesFailInTheStoreInsteadOfComingBackEmpty() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        publication.publish(new PublishProblemCommand(11L, drafts.revision, "JAVA_21", ENV, ACTOR,
                "req-1"));

        // Simulate a volume whose object went missing after publication.
        store.remove(manifests.liveByDraft.getFirst().contentDigest());

        assertThatThrownBy(() -> snapshots.readServed(11L))
                .isInstanceOf(ArtifactStorageException.class);
    }

    @Test
    void aHistoricalVersionIsReadableByVersionNumberAfterWithdrawal() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        publication.publish(new PublishProblemCommand(11L, drafts.revision, "JAVA_21", ENV, ACTOR,
                "req-1"));
        DraftContent publishedContent = drafts.content;

        drafts.revision = 4L;
        drafts.content = DraftContent.of("Two Sum (edited)", "edited", "input", "output",
                Difficulty.HARD, List.of("edited"), 1000, 2000, 256);

        // The version is still readable by number, drafted over or not.
        PublishedContent served = snapshots.read(11L, 1);
        assertThat(served.content()).isEqualTo(publishedContent);
        assertThat(served.content().statement()).isNotEqualTo("edited");
    }

    @Test
    void thePublishedProgramIsReadableByLanguage() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        publication.publish(new PublishProblemCommand(11L, drafts.revision, "JAVA_21", ENV, ACTOR,
                "req-1"));
        ProblemVersion version = versions.rows.getFirst();
        String publishedProgram = store.text(programs.live.getFirst().contentDigest());

        programs.live.set(0, new DraftProgram(31L, 22L, ValidationLanguage.JAVA_21,
                digestOf("replacement"), 11L, "Validation.java", PublicationFixture.NOW));
        store.put(digestOf("replacement"), "replacement");

        PublishedContent.ResolvedProgram program = snapshots
                .readProgram(version.id(), ValidationLanguage.JAVA_21)
                .orElseThrow();
        assertThat(program.text()).isEqualTo(publishedProgram);
        assertThat(program.text()).isNotEqualTo("replacement");
        assertThat(program.contentDigest())
                .isEqualTo(versions.snapshots.get(version.id()).programs().getFirst()
                        .contentDigest());
    }

    private static String digestOf(String text) {
        try {
            return java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256")
                            .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /**
     * A content-addressed store double that enforces the real contract: reading verifies the digest
     * and the size, so a missing or altered object fails rather than returning nothing.
     */
    private static final class FakeStore implements ArtifactStore {
        private final Map<String, byte[]> objects = new HashMap<>();

        @Override
        public StoredArtifact store(java.io.InputStream content) {
            throw new UnsupportedOperationException();
        }

        @Override
        public byte[] read(String contentDigest, long expectedByteSize) {
            byte[] bytes = objects.get(contentDigest);
            if (bytes == null) {
                throw new ArtifactStorageException("missing object " + contentDigest);
            }
            if (bytes.length != expectedByteSize) {
                throw new ArtifactStorageException("size mismatch for " + contentDigest);
            }
            return bytes.clone();
        }

        void put(String text) {
            put(digestOf(text), text);
        }

        void put(String contentDigest, String text) {
            objects.put(contentDigest, text.getBytes(StandardCharsets.UTF_8));
        }

        void remove(String contentDigest) {
            objects.remove(contentDigest);
        }

        String text(String contentDigest) {
            byte[] bytes = objects.get(contentDigest);
            return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
        }

        }
}