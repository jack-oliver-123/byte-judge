package com.jack.bytejudge.contest.contest.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.contest.contest.application.ContestPlayService;
import com.jack.bytejudge.contest.contest.application.ContestService;
import com.jack.bytejudge.contest.contest.application.ContestViews.ContestProblemView;
import com.jack.bytejudge.contest.contest.application.ContestViews.StandingsView;
import com.jack.bytejudge.contest.contest.application.StandingsService;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException.Reason;
import com.jack.bytejudge.contest.contest.interfaces.http.dto.ContestRequestDtos;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** C-side contest routes; identity is always derived from the shared session. */
@RestController
@RequestMapping(value = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public final class ContestController {
    private final ContestService contests;
    private final ContestPlayService play;
    private final StandingsService standings;

    public ContestController(ContestService contests, ContestPlayService play,
                             StandingsService standings) {
        this.contests = contests;
        this.play = play;
        this.standings = standings;
    }

    @GetMapping("/contests")
    ApiResponse<Object> list(@AuthenticationPrincipal SessionIdentity identity,
                             @RequestParam(required = false) String keyword,
                             @RequestParam(required = false) String from,
                             @RequestParam(required = false) String to,
                             @RequestParam(required = false) String status,
                             @RequestParam(required = false) String category,
                             @RequestParam(defaultValue = "1") int pageNum,
                             @RequestParam(defaultValue = "20") int pageSize,
                             HttpServletRequest request) {
        return ApiResponse.success(contests.listContests(userId(identity), keyword, instant(from), instant(to),
                status, category, pageNum, pageSize), RequestLogFilter.requestId(request));
    }

    @GetMapping("/contests/{id:\\d+}")
    ApiResponse<Object> detail(@PathVariable long id, @AuthenticationPrincipal SessionIdentity identity,
                               HttpServletRequest request) {
        return ApiResponse.success(contests.detail(id, userId(identity)),
                RequestLogFilter.requestId(request));
    }

    @PostMapping("/contests/{id:\\d+}/register")
    ApiResponse<Object> register(@PathVariable long id, @AuthenticationPrincipal SessionIdentity identity,
                                 HttpServletRequest request) {
        var registration = contests.register(id, requireUser(identity));
        return ApiResponse.success(Map.of("contestId", Long.toString(id),
                "registered", "true", "registrationRevision", Long.toString(registration.revision())),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/me/contests")
    ApiResponse<Object> myContests(@AuthenticationPrincipal SessionIdentity identity,
                                   @RequestParam(required = false) String status,
                                   @RequestParam(required = false) String from,
                                   @RequestParam(required = false) String to,
                                   @RequestParam(defaultValue = "1") int pageNum,
                                   @RequestParam(defaultValue = "20") int pageSize,
                                   HttpServletRequest request) {
        return ApiResponse.success(contests.myContests(requireUser(identity), status,
                instant(from), instant(to), pageNum, pageSize), RequestLogFilter.requestId(request));
    }

    @GetMapping("/contests/{id:\\d+}/problems")
    ApiResponse<List<ContestProblemView>> problems(@PathVariable long id,
                                                   @AuthenticationPrincipal SessionIdentity identity,
                                                   HttpServletRequest request) {
        return ApiResponse.success(play.problems(id, userId(identity)), RequestLogFilter.requestId(request));
    }

    @GetMapping("/contests/{id:\\d+}/problems/{position:\\d+}")
    ApiResponse<ContestProblemView> problem(@PathVariable long id, @PathVariable int position,
                                            @AuthenticationPrincipal SessionIdentity identity,
                                            HttpServletRequest request) {
        return ApiResponse.success(play.problem(id, position, userId(identity)),
                RequestLogFilter.requestId(request));
    }

    @PostMapping(value = "/contests/{id:\\d+}/runs", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Map<String, String>> run(@PathVariable long id,
                                         @AuthenticationPrincipal SessionIdentity identity,
                                         @RequestBody byte[] body, HttpServletRequest request) {
        var dto = ContestRequestDtos.read(body, ContestRequestDtos.ContestRunRequest.class);
        long runId = play.run(id, requireUser(identity),
                ContestRequestDtos.positiveInt(dto.position(), "position"),
                dto.sourceCode(), dto.customInput(), dto.requestKey());
        return ApiResponse.success(Map.of("runId", Long.toString(runId)),
                RequestLogFilter.requestId(request));
    }

    @PostMapping(value = "/contests/{id:\\d+}/submissions", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Map<String, String>> submit(@PathVariable long id,
                                            @AuthenticationPrincipal SessionIdentity identity,
                                            @RequestBody byte[] body, HttpServletRequest request) {
        var dto = ContestRequestDtos.read(body, ContestRequestDtos.ContestSubmissionRequest.class);
        long submissionId = play.submit(id, requireUser(identity),
                ContestRequestDtos.positiveInt(dto.position(), "position"),
                ContestRequestDtos.positive(dto.problemId(), "problemId"),
                ContestRequestDtos.positive(dto.versionId(), "versionId"),
                dto.language(), dto.environmentId(), dto.sourceCode(), dto.requestKey(),
                dto.scenario());
        return ApiResponse.success(Map.of("submissionId", Long.toString(submissionId)),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/contests/{id:\\d+}/standings")
    ApiResponse<StandingsView> standings(@PathVariable long id, HttpServletRequest request) {
        return ApiResponse.success(standings.standings(id), RequestLogFilter.requestId(request));
    }

    @GetMapping("/contests/{id:\\d+}/my-result")
    ApiResponse<Object> myResult(@PathVariable long id,
                                 @AuthenticationPrincipal SessionIdentity identity,
                                 HttpServletRequest request) {
        long userId = requireUser(identity);
        var view = standings.standings(id);
        var entry = view.entries().stream().filter(e -> e.userId().equals(Long.toString(userId)))
                .findFirst().orElse(null);
        return ApiResponse.success(Map.of("contestId", Long.toString(id),
                "rank", entry == null ? null : entry.rank(),
                "solved", entry == null ? 0 : entry.solved(),
                "penalty", entry == null ? 0 : entry.penalty(),
                "participation", entry == null ? "未参赛" : "已参赛",
                "settlementStatus", view.settlementStatus()), RequestLogFilter.requestId(request));
    }

    private static Long userId(SessionIdentity identity) {
        return identity == null ? null : identity.userId();
    }

    private static long requireUser(SessionIdentity identity) {
        if (identity == null) {
            throw new ContestRejectedException(Reason.NOT_REGISTERED, "请先登录。");
        }
        return identity.userId();
    }

    private static Instant instant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (RuntimeException invalid) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "时间筛选需使用 ISO 8601 格式。");
        }
    }
}
