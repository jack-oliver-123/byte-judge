package com.jack.bytejudge.judge.userrun.interfaces.http.dto;

import com.jack.bytejudge.judge.userrun.domain.UserRunOutcome;

/** Wire shape of a terminal user-run result; stdout/stderr are already display-bounded. */
public record UserRunResultDto(String runId, String status, String stdout, String stderr,
                               boolean stdoutTruncated, boolean stderrTruncated) {
    public static UserRunResultDto of(String runId, UserRunOutcome outcome) {
        return new UserRunResultDto(runId, outcome.status(), outcome.stdout(), outcome.stderr(),
                outcome.stdoutTruncated(), outcome.stderrTruncated());
    }
}
