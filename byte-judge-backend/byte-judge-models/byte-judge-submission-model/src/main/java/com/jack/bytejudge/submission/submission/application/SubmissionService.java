package com.jack.bytejudge.submission.submission.application;

import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository.Aggregate;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository.RoundRecord;
import com.jack.bytejudge.submission.submission.application.port.SubmissionRepository.SubmissionRecord;
import com.jack.bytejudge.submission.submission.domain.InvalidSubmissionException;
import com.jack.bytejudge.submission.submission.domain.RequestKey;
import com.jack.bytejudge.submission.submission.domain.RequestKeyConflictException;
import com.jack.bytejudge.submission.submission.domain.SubmissionNotFoundException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

/** Submission acceptance, ownership reads and derived personal statistics. */
public class SubmissionService {
    private static final int MAX_SOURCE_BYTES = 64 * 1024;

    private final SubmissionRepository submissions;
    private final SubmissionExecutor executor;

    public SubmissionService(SubmissionRepository submissions) {
        this(submissions, null);
    }

    public SubmissionService(SubmissionRepository submissions, SubmissionExecutor executor) {
        this.submissions = submissions;
        this.executor = executor;
    }

    /**
     * FR-06: validate first, then confirm idempotency. The userId comes from the session; the body
     * cannot supply one. Version/visibility checks belong to the caller, which holds the published
     * snapshot facts.
     */
    public long accept(long userId, long problemId, long readVersionId, String language,
                       String environmentId, String sourceCode, String requestKey, String scenario) {
        if (sourceCode == null || sourceCode.getBytes(StandardCharsets.UTF_8).length > MAX_SOURCE_BYTES
                || !"JAVA_21".equals(language) || environmentId == null || environmentId.isBlank()) {
            throw new InvalidSubmissionException("Invalid submission payload.");
        }
        String acceptedScenario = scenario == null || scenario.isBlank() ? "PRACTICE" : scenario;
        // Only the trusted contest internal entry point may set CONTEST or AFTER_CONTEST.
        if (!"PRACTICE".equals(acceptedScenario)) {
            throw new InvalidSubmissionException("Invalid submission scenario: only PRACTICE is allowed here.");
        }
        String digest = RequestKey.digest(requestKey, problemId, readVersionId, language,
                environmentId, sourceCode);
        var previous = submissions.findByRequestKey(userId, requestKey);
        if (previous.isPresent()) {
            SubmissionRecord existing = submissions.findOwned(userId, previous.get()).orElseThrow();
            if (!digest.equals(existing.payloadDigest())) {
                throw new RequestKeyConflictException();
            }
            return existing.id(); // exact retry: FR-06 BR-06
        }
        long id = submissions.insert(new SubmissionRepository.SubmissionRecord(0L, userId, problemId,
                readVersionId, environmentId, language, sourceCode, requestKey, digest,
                acceptedScenario, null, null, null, "WAITING", null, Instant.now()));
        if (executor != null) {
            executor.execute(id, problemId, readVersionId, language, environmentId, sourceCode);
        }
        return id;
    }

    public SubmissionRecord detail(long userId, long submissionId) {
        return submissions.findOwned(userId, submissionId).orElseThrow(SubmissionNotFoundException::new);
    }

    public List<RoundRecord> rounds(long userId, long submissionId) {
        detail(userId, submissionId); // ownership gate before any round data is returned
        return submissions.findRounds(userId, submissionId);
    }

    public SubmissionPage history(long userId, HistoryFilters filters, int pageNum, int pageSize) {
        if (pageNum < 1 || pageSize != 10 && pageSize != 20 && pageSize != 50) {
            throw new InvalidSubmissionException("Invalid pagination parameters.");
        }
        int total = (int) Math.min(Integer.MAX_VALUE, submissions.count(userId, filters));
        List<SubmissionRecord> rows = total == 0 ? List.of()
                : submissions.findPage(userId, filters, (long) (pageNum - 1) * pageSize, pageSize);
        return new SubmissionPage(rows, total, pageNum, pageSize);
    }

    /** FR-10: only effective AC submissions count, and a problem is passed once. */
    public Statistics statistics(long userId) {
        Aggregate aggregate = submissions.aggregate(userId);
        return new Statistics(count(aggregate.submissions()), count(aggregate.accepted()),
                aggregate.passedProblemIds().size(), aggregate.passedProblemIds());
    }

    private static int count(long value) {
        return (int) Math.min(Integer.MAX_VALUE, value);
    }

    public record SubmissionPage(List<SubmissionRecord> items, int total, int pageNum, int pageSize) {
    }

    public record Statistics(int submissions, int accepted, int passedProblems,
                             List<Long> passedProblemIds) {
    }
}
