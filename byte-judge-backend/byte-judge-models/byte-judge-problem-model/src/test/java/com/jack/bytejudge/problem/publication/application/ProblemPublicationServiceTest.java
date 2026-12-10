package com.jack.bytejudge.problem.publication.application;

import com.jack.bytejudge.problem.admin.domain.DraftValidationException;
import com.jack.bytejudge.problem.admin.domain.ProblemNotFoundException;
import com.jack.bytejudge.problem.admin.domain.model.ProblemStatus;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEvent;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditOutcome;
import com.jack.bytejudge.problem.publication.PublicationFixture;
import com.jack.bytejudge.problem.publication.PublicationFixture.FakeDrafts;
import com.jack.bytejudge.problem.publication.PublicationFixture.FakeRounds;
import com.jack.bytejudge.problem.publication.PublicationFixture.FakeVersions;
import com.jack.bytejudge.problem.publication.PublicationFixture.RecordingAudit;
import com.jack.bytejudge.problem.publication.application.command.PublishProblemCommand;
import com.jack.bytejudge.problem.publication.application.command.WithdrawProblemCommand;
import com.jack.bytejudge.problem.publication.application.result.PublicationState;
import com.jack.bytejudge.problem.publication.domain.ProblemNotWithdrawableException;
import com.jack.bytejudge.problem.publication.domain.PublicationGateReason;
import com.jack.bytejudge.problem.publication.domain.PublishGateException;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersion;
import com.jack.bytejudge.problem.publication.domain.model.ProblemVersionStatus;
import org.junit.jupiter.api.Test;

import static com.jack.bytejudge.problem.publication.PublicationFixture.ACTOR;
import static com.jack.bytejudge.problem.publication.PublicationFixture.ENV;
import static com.jack.bytejudge.problem.publication.PublicationFixture.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The publish gate (spec 004 D5) without a container: three-way matching, idempotent replay and the
 * withdrawal preconditions. SQL-level constraints are covered by ProblemPublicationMigrationTest.
 */
class ProblemPublicationServiceTest {
    private final PublicationFixture fixture = new PublicationFixture();
    private final FakeDrafts drafts = fixture.drafts;
    private final FakeRounds rounds = fixture.rounds;
    private final FakeVersions versions = fixture.versions;
    private final RecordingAudit audit = fixture.audit;
    private final ProblemPublicationService service = fixture.service();

    @Test
    void aMatchingPassCreatesTheFirstVersionAndPointsTheProblemAtIt() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);

        PublicationState published = service.publish(publishCommand(drafts.revision));

        assertThat(published.problemStatus()).isEqualTo(ProblemStatus.PUBLISHED);
        assertThat(published.repeated()).isFalse();
        assertThat(published.version()).satisfies(version -> {
            assertThat(version.versionNo()).isEqualTo(1);
            assertThat(version.status()).isEqualTo(ProblemVersionStatus.PUBLISHED);
            assertThat(version.draftRevision()).isEqualTo(drafts.revision);
            assertThat(version.contentDigest()).isEqualTo(fixture.digest());
            assertThat(version.language()).isEqualTo("JAVA_21");
            assertThat(version.environmentId()).isEqualTo(ENV);
            assertThat(version.validationRoundId()).isEqualTo(rounds.rounds.get(0).id());
            assertThat(version.publishedAt()).isEqualTo(NOW);
        });
        assertThat(drafts.status).isEqualTo(ProblemStatus.PUBLISHED);
        assertThat(drafts.everPublished).isTrue();
        assertThat(versions.rows).singleElement()
                .extracting(ProblemVersion::id).isEqualTo(published.version().id());
        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.PROBLEM_PUBLISH);
            assertThat(entry.outcome()).isEqualTo(ProblemAuditOutcome.SUCCESS);
            assertThat(entry.reason()).isEqualTo("V1");
        });
    }

    @Test
    void aStaleExpectedRevisionIsRefusedWithTheCurrentRevisionAndFingerprint() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);

        assertThatThrownBy(() -> service.publish(publishCommand(drafts.revision - 1)))
                .isInstanceOfSatisfying(PublishGateException.class, rejected -> {
                    assertThat(rejected.reason()).isEqualTo(PublicationGateReason.REVISION_CHANGED);
                    assertThat(rejected.currentRevision()).isEqualTo(drafts.revision);
                    assertThat(rejected.currentContentDigest()).isEqualTo(fixture.digest());
                });
        assertThat(versions.rows).isEmpty();
        assertThat(drafts.status).isEqualTo(ProblemStatus.DRAFT);
        // The refusal is audited after the rollback, otherwise the audit row would vanish with it.
        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.PROBLEM_PUBLISH);
            assertThat(entry.outcome()).isEqualTo(ProblemAuditOutcome.REJECTED);
            assertThat(entry.reason()).isEqualTo("REVISION_CHANGED");
        });
    }

    @Test
    void contentChangedAfterThePassIsRefused() {
        // A pass for the same revision but another fingerprint: what a changed program or test-data
        // file looks like when the revision did not move.
        rounds.pass(drafts.revision, "b".repeat(64), ENV);

        assertThatThrownBy(() -> service.publish(publishCommand(drafts.revision)))
                .isInstanceOfSatisfying(PublishGateException.class, rejected ->
                        assertThat(rejected.reason()).isEqualTo(PublicationGateReason.CONTENT_CHANGED));
        assertThat(versions.rows).isEmpty();
        assertThat(audit.entries).singleElement()
                .extracting(ProblemAuditEntry::reason).isEqualTo("CONTENT_CHANGED");
    }

    @Test
    void aPassFromAnotherEnvironmentCannotPublish() {
        rounds.pass(drafts.revision, fixture.digest("java-21-staging"), "java-21-staging");

        assertThatThrownBy(() -> service.publish(publishCommand(drafts.revision)))
                .isInstanceOfSatisfying(PublishGateException.class, rejected ->
                        assertThat(rejected.reason())
                                .isEqualTo(PublicationGateReason.ENVIRONMENT_MISMATCH));
        assertThat(versions.rows).isEmpty();
    }

    @Test
    void aDraftWithoutAPassedRoundIsRefused() {
        assertThatThrownBy(() -> service.publish(publishCommand(drafts.revision)))
                .isInstanceOfSatisfying(PublishGateException.class, rejected ->
                        assertThat(rejected.reason())
                                .isEqualTo(PublicationGateReason.VALIDATION_NOT_PASSED));
        assertThat(versions.rows).isEmpty();
    }

    @Test
    void aFailedRoundDoesNotSatisfyTheGate() {
        rounds.fail(drafts.revision, fixture.digest(), ENV);

        assertThatThrownBy(() -> service.publish(publishCommand(drafts.revision)))
                .isInstanceOfSatisfying(PublishGateException.class, rejected ->
                        assertThat(rejected.reason())
                                .isEqualTo(PublicationGateReason.VALIDATION_NOT_PASSED));
    }

    @Test
    void repeatingTheSamePublishIsIdempotent() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        PublicationState first = service.publish(publishCommand(drafts.revision));

        PublicationState repeated = service.publish(publishCommand(drafts.revision));

        assertThat(repeated.repeated()).isTrue();
        assertThat(repeated.version().id()).isEqualTo(first.version().id());
        assertThat(repeated.version().versionNo()).isEqualTo(1);
        assertThat(versions.rows).hasSize(1);
        assertThat(audit.entries).hasSize(1);
    }

    @Test
    void publishingAgainAfterTheDraftMovedIsAConflict() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        service.publish(publishCommand(drafts.revision));
        drafts.revision++;

        assertThatThrownBy(() -> service.publish(publishCommand(drafts.revision)))
                .isInstanceOfSatisfying(PublishGateException.class, rejected ->
                        assertThat(rejected.reason())
                                .isEqualTo(PublicationGateReason.ALREADY_PUBLISHED));
        assertThat(versions.rows).hasSize(1);
    }

    @Test
    void aDeletedProblemIsNotFound() {
        drafts.deleted = true;

        assertThatThrownBy(() -> service.publish(publishCommand(drafts.revision)))
                .isInstanceOf(ProblemNotFoundException.class);
        assertThat(versions.rows).isEmpty();
    }

    @Test
    void aBlankEnvironmentIsRejectedBeforeAnythingIsRead() {
        assertThatThrownBy(() -> service.publish(new PublishProblemCommand(11L, drafts.revision,
                "JAVA_21", " ", ACTOR, "r")))
                .isInstanceOf(DraftValidationException.class);
        assertThat(versions.rows).isEmpty();
    }

    @Test
    void anUnsupportedLanguageIsRejected() {
        assertThatThrownBy(() -> service.publish(new PublishProblemCommand(11L, drafts.revision,
                "JAVA_8", ENV, ACTOR, "r")))
                .isInstanceOf(DraftValidationException.class);
    }

    @Test
    void withdrawalStopsServingButKeepsTheVersionRow() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        PublicationState published = service.publish(publishCommand(drafts.revision));

        PublicationState withdrawn = service.withdraw(withdrawCommand(drafts.revision));

        assertThat(withdrawn.problemStatus()).isEqualTo(ProblemStatus.DRAFT);
        assertThat(withdrawn.repeated()).isFalse();
        assertThat(withdrawn.version()).satisfies(version -> {
            assertThat(version.id()).isEqualTo(published.version().id());
            assertThat(version.status()).isEqualTo(ProblemVersionStatus.WITHDRAWN);
            assertThat(version.withdrawnAt()).isEqualTo(NOW);
        });
        assertThat(drafts.status).isEqualTo(ProblemStatus.DRAFT);
        assertThat(versions.rows).hasSize(1);
        assertThat(audit.entries).extracting(ProblemAuditEntry::event)
                .containsExactly(ProblemAuditEvent.PROBLEM_PUBLISH, ProblemAuditEvent.PROBLEM_WITHDRAW);
    }

    @Test
    void repeatingTheWithdrawalIsIdempotent() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        service.publish(publishCommand(drafts.revision));
        service.withdraw(withdrawCommand(drafts.revision));

        PublicationState repeated = service.withdraw(withdrawCommand(drafts.revision));

        assertThat(repeated.repeated()).isTrue();
        assertThat(repeated.version().status()).isEqualTo(ProblemVersionStatus.WITHDRAWN);
        assertThat(audit.entries).extracting(ProblemAuditEntry::event)
                .containsExactly(ProblemAuditEvent.PROBLEM_PUBLISH, ProblemAuditEvent.PROBLEM_WITHDRAW);
    }

    @Test
    void withdrawingSomethingThatWasNeverPublishedIsRejected() {
        assertThatThrownBy(() -> service.withdraw(withdrawCommand(drafts.revision)))
                .isInstanceOf(ProblemNotWithdrawableException.class);
        assertThat(audit.entries).singleElement().satisfies(entry -> {
            assertThat(entry.event()).isEqualTo(ProblemAuditEvent.PROBLEM_WITHDRAW);
            assertThat(entry.outcome()).isEqualTo(ProblemAuditOutcome.REJECTED);
            assertThat(entry.reason()).isEqualTo("NOT_PUBLISHED");
        });
    }

    @Test
    void aStaleWithdrawalIsAConflict() {
        rounds.pass(drafts.revision, fixture.digest(), ENV);
        service.publish(publishCommand(drafts.revision));

        assertThatThrownBy(() -> service.withdraw(withdrawCommand(drafts.revision - 1)))
                .isInstanceOfSatisfying(PublishGateException.class, rejected ->
                        assertThat(rejected.reason()).isEqualTo(PublicationGateReason.REVISION_CHANGED));
        assertThat(drafts.status).isEqualTo(ProblemStatus.PUBLISHED);
        assertThat(audit.entries).extracting(ProblemAuditEntry::event)
                .containsExactly(ProblemAuditEvent.PROBLEM_PUBLISH, ProblemAuditEvent.PROBLEM_WITHDRAW);
        assertThat(audit.entries.get(1).outcome()).isEqualTo(ProblemAuditOutcome.REJECTED);
    }

    @Test
    void theCurrentProjectionReportsTheServedVersionOrNothing() {
        assertThat(service.current(11L).version()).isNull();
        assertThat(service.current(11L).problemStatus()).isEqualTo(ProblemStatus.DRAFT);

        rounds.pass(drafts.revision, fixture.digest(), ENV);
        PublicationState published = service.publish(publishCommand(drafts.revision));

        assertThat(service.current(11L).version().id()).isEqualTo(published.version().id());
        assertThat(service.current(11L).problemStatus()).isEqualTo(ProblemStatus.PUBLISHED);
    }

    private PublishProblemCommand publishCommand(long expectedRevision) {
        return new PublishProblemCommand(11L, expectedRevision, "JAVA_21", ENV, ACTOR, "request");
    }

    private WithdrawProblemCommand withdrawCommand(long expectedRevision) {
        return new WithdrawProblemCommand(11L, expectedRevision, ACTOR, "request");
    }
}
