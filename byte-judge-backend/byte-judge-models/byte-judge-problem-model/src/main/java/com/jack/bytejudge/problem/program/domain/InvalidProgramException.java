package com.jack.bytejudge.problem.program.domain;

/**
 * The program cannot be accepted at the protocol or content boundary. The message is internal
 * classification only; API responses use the frozen {@code INVALID_REQUEST} contract.
 */
public class InvalidProgramException extends RuntimeException {
    public InvalidProgramException(String reason) {
        super(reason, null, false, false);
    }
}
