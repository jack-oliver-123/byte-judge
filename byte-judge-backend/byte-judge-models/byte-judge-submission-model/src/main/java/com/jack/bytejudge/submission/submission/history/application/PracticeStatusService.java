package com.jack.bytejudge.submission.submission.history.application;

import com.jack.bytejudge.submission.submission.history.application.port.PracticeStatusRepository;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** BR-07: personal practice status is owned by the submission service and keyed by problemId. */
public class PracticeStatusService {
    public enum Status { UNTRIED, ATTEMPTED, PASSED }

    private final PracticeStatusRepository repository;

    public PracticeStatusService(PracticeStatusRepository repository) {
        this.repository = repository;
    }

    /** Failure is unknown, never UNTRIED: callers must fail closed rather than hide a record. */
    public Status status(long userId, long problemId) {
        Set<String> verdicts = repository.verdictsFor(userId, problemId);
        if (verdicts.contains("AC")) {
            return Status.PASSED;
        }
        return verdicts.isEmpty() ? Status.UNTRIED : Status.ATTEMPTED;
    }

    /** Used only to filter the current visible catalogue; no interaction with hidden problems. */
    public Set<Long> problemsWithStatus(long userId, Status status, List<Long> visibleProblemIds) {
        Set<Long> visible = new HashSet<>(visibleProblemIds);
        Set<Long> any = new HashSet<>(repository.problemIdsWithAny(userId));
        Set<Long> ac = new HashSet<>(repository.problemIdsWithAc(userId));
        return switch (status) {
            case PASSED -> intersect(visible, ac);
            case ATTEMPTED -> subtract(intersect(visible, any), ac);
            case UNTRIED -> subtract(visible, any);
        };
    }

    private static Set<Long> intersect(Set<Long> left, Set<Long> right) {
        Set<Long> result = new HashSet<>(left);
        result.retainAll(right);
        return result;
    }

    private static Set<Long> subtract(Set<Long> left, Set<Long> right) {
        Set<Long> result = new HashSet<>(left);
        result.removeAll(right);
        return result;
    }
}
