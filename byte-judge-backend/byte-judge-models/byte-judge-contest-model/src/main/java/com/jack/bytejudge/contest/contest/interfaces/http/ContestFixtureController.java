package com.jack.bytejudge.contest.contest.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.InternalCallGuard;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.contest.contest.application.ContestService;
import com.jack.bytejudge.contest.contest.application.StandingsService;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException.Reason;
import com.jack.bytejudge.contest.contest.interfaces.http.dto.ContestRequestDtos;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Controlled, non-browser publication source for private contest problems and schedules. */
@RestController
public final class ContestFixtureController {
    private final InternalCallGuard guard;
    private final boolean fixtureEnabled;
    private final ContestService contests;
    private final StandingsService standings;

    public ContestFixtureController(ContestService contests, StandingsService standings,
                                    @org.springframework.beans.factory.annotation.Qualifier("contestFixtureGuard")
                                    InternalCallGuard fixtureGuard,
                                    @org.springframework.beans.factory.annotation.Value(
                                            "${byte-judge.contest.fixture-enabled:false}") boolean fixtureEnabled) {
        this.guard = fixtureGuard;
        this.fixtureEnabled = fixtureEnabled;
        this.contests = contests;
        this.standings = standings;
    }

    @PostMapping(value = "/internal/v1/contests/fixture/publish",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Map<String, String>> publish(@RequestBody byte[] body, HttpServletRequest request) {
        check(request);
        var dto = ContestRequestDtos.read(body, ContestRequestDtos.FixturePublishRequest.class);
        List<ContestService.FixtureProblem> problems = new java.util.ArrayList<>();
        if (dto.problems() != null) {
            for (var p : dto.problems()) {
                problems.add(new ContestService.FixtureProblem(
                        ContestRequestDtos.positiveInt(p.position(), "position"),
                        ContestRequestDtos.positive(p.problemId(), "problemId"),
                        ContestRequestDtos.positive(p.versionId(), "versionId"),
                        p.problemNo(), p.versionNo(), p.title(), p.difficulty(), p.tags(),
                        p.statement(), p.inputDescription(), p.outputDescription(),
                        p.timeLimitCpuMs(), p.timeLimitWallMs(), p.memoryLimitMiB(),
                        p.language(), p.environmentId(), p.samples(), p.material()));
            }
        }
        long id = contests.publishFixture(new ContestService.FixtureCommand(dto.name(), dto.description(),
                instant(dto.startAt()), instant(dto.endAt()), caller(request), problems));
        return ApiResponse.success(Map.of("contestId", Long.toString(id)),
                RequestLogFilter.requestId(request));
    }

    @PostMapping(value = "/internal/v1/contests/fixture/{id:\\d+}/reschedule",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Void> reschedule(@PathVariable long id, @RequestBody byte[] body,
                                 HttpServletRequest request) {
        check(request);
        var dto = ContestRequestDtos.read(body, ContestRequestDtos.FixtureRescheduleRequest.class);
        contests.rescheduleFixture(id, instant(dto.startAt()), instant(dto.endAt()), caller(request));
        return ApiResponse.success(null, RequestLogFilter.requestId(request));
    }

    @PostMapping(value = "/internal/v1/contests/fixture/{id:\\d+}/cancel",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Void> cancel(@PathVariable long id, HttpServletRequest request) {
        check(request);
        contests.cancelFixture(id, caller(request));
        return ApiResponse.success(null, RequestLogFilter.requestId(request));
    }

    @PostMapping(value = "/internal/v1/contests/{id:\\d+}/rejudge",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Void> rejudge(@PathVariable long id, @RequestBody byte[] body,
                              HttpServletRequest request) {
        check(request);
        var dto = ContestRequestDtos.read(body, ContestRequestDtos.FixtureRejudgeRequest.class);
        standings.rejudge(id, ContestRequestDtos.positive(dto.submissionId(), "submissionId"),
                dto.verdict());
        return ApiResponse.success(null, RequestLogFilter.requestId(request));
    }

    private void check(HttpServletRequest request) {
        if (!fixtureEnabled || !guard.accepts(request)) {
            throw new ContestRejectedException(Reason.FIXTURE_DISABLED, "受控赛事夹具未启用或身份不合法。");
        }
    }

    private static String caller(HttpServletRequest request) {
        String caller = request.getHeader(InternalCallGuard.CALLER_HEADER);
        return caller == null || caller.length() > 64 ? "fixture" : caller;
    }

    private static Instant instant(String value) {
        try {
            return Instant.parse(value);
        } catch (RuntimeException invalid) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "时间格式必须为 ISO 8601。");
        }
    }
}
