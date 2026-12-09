package com.jack.bytejudge.judge.sandbox;

import com.jack.bytejudge.judge.sandbox.protocol.Cmd;
import com.jack.bytejudge.judge.sandbox.protocol.GoJudgeVersion;
import com.jack.bytejudge.judge.sandbox.protocol.RunResult;

import java.util.List;

/**
 * The go-judge calls the judge service needs, kept behind one port so the wire protocol and the
 * transport stay replaceable.
 *
 * <p>Implementations fail loudly. A refused connection, a non-2xx status or an undecodable body is a
 * {@link SandboxException}; it is never an empty result, a zero measurement or a cached success.
 * This layer performs no retries and no fallback: a repeated write-shaped call could hide a sandbox
 * that is failing, so the caller decides. A sandbox-reported outcome such as
 * {@code Time Limit Exceeded} or {@code Nonzero Exit Status} is a normal result, not an exception.
 */
public interface GoJudgeClient {

    /** Reads {@code GET /version}: the sandbox build identity and the capabilities it advertises. */
    GoJudgeVersion version();

    /**
     * Posts {@code POST /run} with one entry per command and returns one result per command, in
     * request order. Limits, files and copy-in/out declarations are passed through unchanged.
     *
     * @throws IllegalArgumentException when no command is given; the sandbox would answer with an
     *     empty array and there would be nothing to report.
     */
    List<RunResult> run(List<Cmd> commands);

    /** Reads {@code GET /file/{fileId}}: the exact bytes of a file the sandbox cached for a request. */
    byte[] fetchFile(String fileId);

    /**
     * Calls {@code DELETE /file/{fileId}} so the sandbox releases a cached file.
     *
     * @throws IllegalArgumentException when the identifier is blank; a cached file cannot be
     *     addressed without one.
     */
    void deleteFile(String fileId);
}
