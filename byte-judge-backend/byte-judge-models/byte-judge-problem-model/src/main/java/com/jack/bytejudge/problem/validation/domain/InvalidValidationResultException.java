package com.jack.bytejudge.problem.validation.domain;

/** The write-back does not exactly cover the frozen case set; it is not trusted. */
public final class InvalidValidationResultException extends RuntimeException {

    public InvalidValidationResultException(String message) {
        super(message);
    }
}
