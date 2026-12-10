package com.jack.bytejudge.submission.run.application;

import com.jack.bytejudge.submission.run.application.port.JudgeRunClient;
import com.jack.bytejudge.submission.run.application.port.RunRepository;
import com.jack.bytejudge.submission.submission.domain.InvalidSubmissionException;
import com.jack.bytejudge.submission.submission.domain.SubmissionNotFoundException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/** FR-19: RUN uses custom input, never loads sample/hidden data and never produces AC. */
public class RunService {
    private static final int MAX_SOURCE_BYTES = 64 * 1024;
    private static final int MAX_INPUT_BYTES = 64 * 1024;

    private final RunRepository runs;
    private final JudgeRunClient judge;
    private final String environmentId;
    private final int cpuTimeMs;
    private final int wallTimeMs;
    private final int memoryMiB;

    /** Test-only constructor: no judge call, so domain idempotency can be tested in isolation. */
    public RunService(RunRepository runs) {
        this(runs, null, null, 0, 0, 0);
    }

    public RunService(RunRepository runs, JudgeRunClient judge, String environmentId,
                      int cpuTimeMs, int wallTimeMs, int memoryMiB) {
        this.runs = runs;
        this.judge = judge;
        this.environmentId = environmentId;
        this.cpuTimeMs = cpuTimeMs;
        this.wallTimeMs = wallTimeMs;
        this.memoryMiB = memoryMiB;
    }

    public long submit(long userId, long problemId, String sourceCode, String customInput,
                       String requestKey) {
        if (sourceCode == null || sourceCode.getBytes(StandardCharsets.UTF_8).length > MAX_SOURCE_BYTES
                || requestKey == null || requestKey.isBlank() || requestKey.length() > 128) {
            throw new InvalidSubmissionException("Invalid run payload.");
        }
        String input = customInput == null ? "" : customInput;
        if (input.getBytes(StandardCharsets.UTF_8).length > MAX_INPUT_BYTES) {
            throw new InvalidSubmissionException("Custom input exceeds 64 KiB.");
        }
        String canonical = requestKey + '\u0000' + problemId + '\u0000' + sourceCode + '\u0000' + input;
        String digest;
        try {
            digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        Optional<RunRepository.RunRecord> previous = runs.findByRequestKey(userId, requestKey);
        if (previous.isPresent()) {
            if (!digest.equals(previous.get().payloadDigest())) {
                throw new com.jack.bytejudge.submission.submission.domain.RequestKeyConflictException();
            }
            return previous.get().id();
        }
        long id = runs.insert(new RunRepository.RunRecord(0L, userId, problemId, sourceCode, input,
                requestKey, digest, "WAITING", null, null, null, false, false,
                Instant.now().toString()));
        if (judge != null) {
            execute(id, sourceCode, input);
        }
        return id;
    }

    /**
     * Calls the judge's internal RUN contract and persists its terminal result before answering,
     * so a C-side poll sees a finite state on its first successful read. The write is conditional on
     * WAITING: a repeated or late judge answer cannot overwrite a completed record.
     */
    private void execute(long runId, String sourceCode, String input) {
        JudgeRunClient.RunResult result;
        try {
            result = judge.execute(new JudgeRunClient.RunRequest(runId, environmentId,
                    cpuTimeMs, wallTimeMs, memoryMiB,
                    Base64.getEncoder().encodeToString(sourceCode.getBytes(StandardCharsets.UTF_8)),
                    Base64.getEncoder().encodeToString(input.getBytes(StandardCharsets.UTF_8))));
        } catch (RuntimeException failure) {
            // A judge fault is a platform condition, never a user-program verdict. Write the
            // terminal SE so the C-side poll resolves; the real cause is in the judge's own log.
            result = new JudgeRunClient.RunResult("SYSTEM_ERROR", "", "", false, false);
        }
        if (!runs.complete(runId, result.status(), result.stdout(), result.stderr(),
                result.stdoutTruncated(), result.stderrTruncated())) {
            throw new IllegalStateException("A completed run could not be written back.");
        }
    }

    public RunRepository.RunRecord detail(long userId, long runId) {
        return runs.findOwned(userId, runId).orElseThrow(SubmissionNotFoundException::new);
    }
}
