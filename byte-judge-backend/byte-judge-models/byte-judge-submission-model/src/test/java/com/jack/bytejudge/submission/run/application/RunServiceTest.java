package com.jack.bytejudge.submission.run.application;

import com.jack.bytejudge.submission.run.application.port.RunRepository;
import com.jack.bytejudge.submission.submission.domain.InvalidSubmissionException;
import com.jack.bytejudge.submission.submission.domain.RequestKeyConflictException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FR-19: RUN is independent, input-bounded and idempotent by its own payload. */
class RunServiceTest {

    @Test
    void sameKeyAndInputReturnTheSameRun() {
        var repo = new FakeRepo();
        var service = new RunService(repo);
        long first = service.submit(1L, 1000L, "code", "input", "key");
        long retry = service.submit(1L, 1000L, "code", "input", "key");
        assertThat(retry).isEqualTo(first);
        assertThat(repo.rows).hasSize(1);
    }

    @Test
    void sameKeyWithDifferentInputIsAConflict() {
        var repo = new FakeRepo();
        var service = new RunService(repo);
        service.submit(1L, 1000L, "code", "input", "key");
        assertThatThrownBy(() -> service.submit(1L, 1000L, "code", "other", "key"))
                .isInstanceOf(RequestKeyConflictException.class);
        assertThat(repo.rows).hasSize(1);
    }

    @Test
    void oversizedCustomInputIsRejectedBeforeStorage() {
        var repo = new FakeRepo();
        var service = new RunService(repo);
        assertThatThrownBy(() -> service.submit(1L, 1000L, "code", "x".repeat(65537), "key"))
                .isInstanceOf(InvalidSubmissionException.class);
        assertThat(repo.rows).isEmpty();
    }

    @Test
    void runDetailIsOwnershipScoped() {
        var repo = new FakeRepo();
        var service = new RunService(repo);
        long id = service.submit(1L, 1000L, "code", "", "key");
        assertThatThrownBy(() -> service.detail(2L, id))
                .isInstanceOf(com.jack.bytejudge.submission.submission.domain.SubmissionNotFoundException.class);
    }

    private static final class FakeRepo implements RunRepository {
        final List<RunRecord> rows = new ArrayList<>();
        long next = 10L;

        @Override
        public long insert(RunRecord row) {
            long id = next++;
            rows.add(new RunRecord(id, row.userId(), row.problemId(), row.sourceCode(),
                    row.customInput(), row.requestKey(), row.payloadDigest(), row.status(),
                    row.verdict(), row.stdout(), row.stderr(), row.stdoutTruncated(),
                    row.stderrTruncated(), row.createdAt()));
            return id;
        }

        @Override
        public Optional<RunRecord> findByRequestKey(long userId, String requestKey) {
            return rows.stream().filter(r -> r.userId() == userId && r.requestKey().equals(requestKey))
                    .findFirst();
        }

        @Override
        public Optional<RunRecord> findOwned(long userId, long runId) {
            return rows.stream().filter(r -> r.userId() == userId && r.id() == runId).findFirst();
        }
    }
}
