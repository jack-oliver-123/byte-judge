package com.jack.bytejudge.contest.contest.application;

import com.jack.bytejudge.contest.contest.application.ContestViews.ContestProblemView;
import com.jack.bytejudge.contest.contest.application.ContestViews.SampleView;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository.ContestProblemRow;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository.ContestRow;
import com.jack.bytejudge.contest.contest.application.port.SubmissionServiceClient;
import com.jack.bytejudge.contest.contest.domain.ContestMaterial;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException.Reason;
import com.jack.bytejudge.contest.contest.domain.ContestRules;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;

/** Frozen problem access, independent runs and trusted contest/after-contest submission routing. */
public class ContestPlayService {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private static final TypeReference<List<SampleView>> SAMPLE_LIST = new TypeReference<>() { };

    private final ContestRepository repository;
    private final SubmissionServiceClient submissions;

    public ContestPlayService(ContestRepository repository, SubmissionServiceClient submissions) {
        this.repository = repository;
        this.submissions = submissions;
    }

    public List<ContestProblemView> problems(long contestId, Long userId) {
        ContestRow contest = repository.findContest(contestId)
                .orElseThrow(() -> new ContestRejectedException(Reason.NOT_FOUND, "赛事不存在或不可访问。"));
        Instant now = repository.now();
        boolean registered = userId != null && repository.findRegistration(contestId, userId).isPresent();
        if (!ContestRules.canReadProblem(contest.publishStatus(), now, contest.startAt(),
                contest.endAt(), registered)) {
            throw new ContestRejectedException(Reason.PROBLEM_NOT_OPEN,
                    contest.publishStatus() == com.jack.bytejudge.contest.contest.domain.ContestRules.PublishStatus.WITHDRAWN
                            ? "赛事已撤销发布，赛题不可访问。"
                            : now.isBefore(contest.startAt())
                                    ? "比赛尚未开始，赛题暂不可见。"
                                    : "仅已报名选手可在比赛中查看赛题（报名已截止）。");
        }
        return repository.findProblems(contestId).stream().map(ContestPlayService::view).toList();
    }

    public ContestProblemView problem(long contestId, int position, Long userId) {
        return problems(contestId, userId).stream()
                .filter(p -> p.position() == position)
                .findFirst()
                .orElseThrow(() -> new ContestRejectedException(Reason.NOT_FOUND, "赛题不存在。"));
    }

    /** Internal material read for the submission service; hidden data never reaches browser views. */
    public ContestMaterial material(long contestId, int position, long versionId) {
        ContestRow contest = repository.findContest(contestId)
                .orElseThrow(() -> new ContestRejectedException(Reason.NOT_FOUND, "赛事不存在或不可访问。"));
        if (contest.publishStatus() != com.jack.bytejudge.contest.contest.domain.ContestRules.PublishStatus.PUBLISHED) {
            throw new ContestRejectedException(Reason.NOT_FOUND, "赛事不存在或不可访问。");
        }
        ContestProblemRow row = repository.findProblem(contestId, position)
                .orElseThrow(() -> new ContestRejectedException(Reason.NOT_FOUND, "赛题不存在。"));
        if (row.versionId() != versionId) {
            throw new ContestRejectedException(Reason.VERSION_CONFLICT, "赛事冻结题版本不匹配。");
        }
        return JSON.readValue(row.materialJson(), ContestMaterial.class);
    }

    public long run(long contestId, long userId, int position, String sourceCode,
                    String customInput, String requestKey) {
        problems(contestId, userId); // access check before any execution
        ContestProblemRow problem = repository.findProblem(contestId, position)
                .orElseThrow(() -> new ContestRejectedException(Reason.NOT_FOUND, "赛题不存在。"));
        return submissions.acceptContestRun(userId, contestId, problem.problemId(),
                sourceCode, customInput, requestKey, problem.environmentId());
    }

    public long submit(long contestId, long userId, int position, long problemId, long versionId,
                       String language, String environmentId, String sourceCode, String requestKey,
                       String scenario) {
        ContestRow contest = repository.findContest(contestId)
                .orElseThrow(() -> new ContestRejectedException(Reason.NOT_FOUND, "赛事不存在或不可访问。"));
        Instant now = repository.now();
        boolean registered = repository.findRegistration(contestId, userId).isPresent();
        String acceptedScenario = scenario == null ? "" : scenario;
        boolean contestRun = "CONTEST".equals(acceptedScenario);
        boolean postContest = "POST_CONTEST".equals(acceptedScenario);
        if (!contestRun && !postContest) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION,
                    "赛事提交必须明确 CONTEST 或 POST_CONTEST 场景。");
        }
        if (contest.publishStatus() != com.jack.bytejudge.contest.contest.domain.ContestRules.PublishStatus.PUBLISHED) {
            throw new ContestRejectedException(Reason.WITHDRAWN, "赛事已撤销发布，不接受提交。");
        }
        if (contestRun && !ContestRules.canContestSubmit(contest.publishStatus(), now,
                contest.startAt(), contest.endAt(), registered)) {
            boolean closed = now.isBefore(contest.startAt()) || !now.isBefore(contest.endAt());
            throw new ContestRejectedException(closed ? Reason.REGISTRATION_CLOSED : Reason.NOT_REGISTERED,
                    closed ? "正式提交受理时间已截止。" : "未报名选手不能提交正式赛题。");
        }
        if (postContest && !ContestRules.canPostContestSubmit(contest.publishStatus(), now, contest.endAt())) {
            throw new ContestRejectedException(Reason.PROBLEM_NOT_OPEN, "比赛尚未结束，不能进行赛后练习。");
        }
        ContestProblemRow problem = repository.findProblem(contestId, position)
                .orElseThrow(() -> new ContestRejectedException(Reason.NOT_FOUND, "赛题不存在。"));
        if (problem.problemId() != problemId || problem.versionId() != versionId
                || !problem.language().equals(language)) {
            throw new ContestRejectedException(Reason.VERSION_CONFLICT, "赛题编号、冻结版本或语言不匹配。");
        }
        if (environmentId == null || environmentId.isBlank()
                || !environmentId.equals(problem.environmentId())) {
            throw new ContestRejectedException(Reason.VERSION_CONFLICT, "执行环境与赛事冻结环境不匹配。");
        }
        return submissions.acceptContestSubmission(new SubmissionServiceClient.ContestSubmissionCommand(
                contestId, userId, problemId, versionId, position, language, environmentId, sourceCode,
                requestKey, contestRun ? "CONTEST" : "POST_CONTEST", contest.startAt(), contest.endAt()))
                .submissionId();
    }

    static ContestProblemView view(ContestProblemRow row) {
        List<String> tags = row.tagsJson() == null ? List.of()
                : JSON.readValue(row.tagsJson(), STRING_LIST);
        List<SampleView> samples = row.samplesJson() == null ? List.of()
                : JSON.readValue(row.samplesJson(), SAMPLE_LIST);
        return new ContestProblemView(Long.toString(row.contestId()), row.position(),
                Long.toString(row.problemId()), Long.toString(row.versionId()), row.problemNo(),
                row.versionNo(), row.title(), row.difficulty(), tags, row.statement(),
                row.inputDescription(), row.outputDescription(), row.timeLimitCpuMs(),
                row.timeLimitWallMs(), row.memoryLimitMiB(), row.language(), samples);
    }
}
