package com.jack.bytejudge.submission.run.application;

import com.jack.bytejudge.submission.run.application.port.JudgeRunClient;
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
    void judgeResultIsWrittenBackBeforeSubmitReturns() {
        var repo = new FakeRepo();
        var judge = new FakeJudge(new JudgeRunClient.RunResult("RUN_COMPLETED", "hello", "warn",
                false, true));
        var service = new RunService(repo, judge, "java21-test", 2000, 5000, 256);

        long id = service.submit(1L, 1000L, "code", "input", "key");

        assertThat(judge.calls).hasSize(1);
        assertThat(judge.calls.getFirst().runId()).isEqualTo(id);
        var stored = repo.findOwned(1L, id).orElseThrow();
        assertThat(stored.status()).isEqualTo("FINISHED");
        assertThat(stored.verdict()).isEqualTo("RUN_COMPLETED");
        assertThat(stored.stdout()).isEqualTo("hello");
        assertThat(stored.stderrTruncated()).isTrue();
    }

    @Test
    void judgeFailureWritesTerminalSystemErrorSoPollingResolves() {
        var repo = new FakeRepo();
        var service = new RunService(repo, request -> {
            throw new RuntimeException("judge down");
        }, "java21-test", 2000, 5000, 256);

        long id = service.submit(1L, 1000L, "code", "input", "key");

        var stored = repo.findOwned(1L, id).orElseThrow();
        assertThat(stored.status()).isEqualTo("FINISHED");
        assertThat(stored.verdict()).isEqualTo("SYSTEM_ERROR");
    }

    @Test
    void runDetailIsOwnershipScoped() {
        var repo = new FakeRepo();
        var service = new RunService(repo);
        long id = service.submit(1L, 1000L, "code", "", "key");
        assertThatThrownBy(() -> service.detail(2L, id))
                .isInstanceOf(com.jack.bytejudge.submission.submission.domain.SubmissionNotFoundException.class);
    }

    private static final class FakeJudge implements JudgeRunClient {
        final java.util.List<RunRequest> calls = new java.util.ArrayList<>();
        private final RunResult result;

        FakeJudge(RunResult result) {
            this.result = result;
        }

        @Override
        public RunResult execute(RunRequest request) {
            calls.add(request);
            return result;
        }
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

        @Override
        public boolean complete(long runId, String verdict, String stdout, String stderr,
                                boolean stdoutTruncated, boolean stderrTruncated) {
            for (int i = 0; i < rows.size(); i++) {
                RunRecord row = rows.get(i);
                if (row.id() == runId && "WAITING".equals(row.status())) {
                    rows.set(i, new RunRecord(row.id(), row.userId(), row.problemId(), row.sourceCode(),
                            row.customInput(), row.requestKey(), row.payloadDigest(), "FINISHED", verdict,
                            stdout, stderr, stdoutTruncated, stderrTruncated, row.createdAt()));
                    return true;
                }
            }
            return false;
        }
    }
}
