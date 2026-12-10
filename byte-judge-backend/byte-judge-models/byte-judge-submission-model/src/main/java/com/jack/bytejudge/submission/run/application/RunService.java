package com.jack.bytejudge.submission.run.application;

import com.jack.bytejudge.submission.run.application.port.RunRepository;
import com.jack.bytejudge.submission.submission.domain.InvalidSubmissionException;
import com.jack.bytejudge.submission.submission.domain.SubmissionNotFoundException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

/** FR-19: RUN uses custom input, never loads sample/hidden data and never produces AC. */
public class RunService {
    private static final int MAX_SOURCE_BYTES = 64 * 1024;
    private static final int MAX_INPUT_BYTES = 64 * 1024;

    private final RunRepository runs;

    public RunService(RunRepository runs) {
        this.runs = runs;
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
        return runs.insert(new RunRepository.RunRecord(0L, userId, problemId, sourceCode, input,
                requestKey, digest, "WAITING", null, null, null, false, false,
                Instant.now().toString()));
    }

    public RunRepository.RunRecord detail(long userId, long runId) {
        return runs.findOwned(userId, runId).orElseThrow(SubmissionNotFoundException::new);
    }
}
