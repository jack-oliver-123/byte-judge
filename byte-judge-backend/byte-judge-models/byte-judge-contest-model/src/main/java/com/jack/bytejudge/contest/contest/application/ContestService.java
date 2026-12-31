package com.jack.bytejudge.contest.contest.application;

import com.jack.bytejudge.contest.contest.application.ContestViews.ContestSummary;
import com.jack.bytejudge.contest.contest.application.ContestViews.MyContestItem;
import com.jack.bytejudge.contest.contest.application.ContestViews.Page;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository.ContestRow;
import com.jack.bytejudge.contest.contest.application.port.ContestRepository.RegistrationRow;
import com.jack.bytejudge.contest.contest.domain.ContestMaterial;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException.Reason;
import com.jack.bytejudge.contest.contest.domain.ContestRules;
import com.jack.bytejudge.contest.contest.domain.ContestRules.PublishStatus;
import com.jack.bytejudge.contest.contest.domain.ContestRules.SettlementStatus;
import com.jack.bytejudge.contest.contest.domain.ContestRules.TimeStatus;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Schedule, controlled fixture publication, registration, browse and personal contest lists. */
public class ContestService {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> VALID_STATUSES = Set.of("UPCOMING", "RUNNING", "ENDED");

    private final ContestRepository repository;
    private final NotificationOutbox outbox;
    private final StandingsService standings;

    public ContestService(ContestRepository repository, NotificationOutbox outbox) {
        this(repository, outbox, null);
    }

    public ContestService(ContestRepository repository, NotificationOutbox outbox,
                          StandingsService standings) {
        this.repository = repository;
        this.outbox = outbox;
        this.standings = standings;
    }

    /** Controlled test/staging publication source; no public contest CRUD is exposed. */
    public long publishFixture(FixtureCommand command) {
        Instant now = repository.now();
        if (command.startAt() == null || command.endAt() == null
                || !command.startAt().isAfter(now) || !command.startAt().isBefore(command.endAt())) {
            throw new ContestRejectedException(Reason.SCHEDULE_INVALID,
                    "比赛开始时间必须在未来且早于结束时间。");
        }
        if (command.name() == null || command.name().isBlank() || command.name().length() > 100
                || command.description() == null || command.description().getBytes(StandardCharsets.UTF_8).length > 1024 * 100) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "赛事名称或简介不合法。");
        }
        if (command.problems() == null || command.problems().isEmpty() || command.problems().size() > 20) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "赛题数量必须为 1～20。");
        }
        Set<Integer> positions = new HashSet<>();
        Set<Long> versions = new HashSet<>();
        List<ContestRepository.ContestProblemRow> rows = new ArrayList<>();
        long contestId = repository.nextId();
        for (FixtureProblem problem : command.problems()) {
            if (problem.position() < 1 || problem.position() > 20 || !positions.add(problem.position())
                    || !versions.add(problem.versionId()) || problem.problemId() <= 0
                    || problem.versionId() <= 0 || problem.title() == null || problem.title().isBlank()
                    || problem.statement() == null || problem.material() == null
                    || problem.material().points() == null || problem.material().points().isEmpty()
                    || problem.material().validationProgramBase64() == null
                    || problem.material().validationProgramDigest() == null
                    || problem.material().validationProgramByteSize() <= 0
                    || problem.environmentId() == null || problem.environmentId().isBlank()
                    || !"JAVA_21".equals(problem.language())) {
                throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "私有赛题快照不完整或题序重复。");
            }
            String samplesJson = JSON.writeValueAsString(problem.samples() == null ? List.of() : problem.samples());
            String tagsJson = JSON.writeValueAsString(problem.tags() == null ? List.of() : problem.tags());
            String digest = sha256(problem.statement() + "\u0000"
                    + JSON.writeValueAsString(problem.material()));
            ContestMaterial frozenMaterial = new ContestMaterial(problem.versionId(), problem.language(),
                    problem.environmentId(), digest, problem.timeLimitCpuMs(), problem.timeLimitWallMs(),
                    problem.memoryLimitMiB(), problem.material().validationProgramDigest(),
                    problem.material().validationProgramByteSize(),
                    problem.material().validationProgramBase64(), problem.material().points());
            String materialJson = JSON.writeValueAsString(frozenMaterial);
            rows.add(new ContestRepository.ContestProblemRow(repository.nextId(), contestId,
                    problem.position(), problem.problemId(), problem.versionId(),
                    problem.problemNo(), problem.versionNo(), problem.title(), problem.difficulty(),
                    tagsJson, problem.statement(), problem.inputDescription() == null ? "" : problem.inputDescription(),
                    problem.outputDescription() == null ? "" : problem.outputDescription(),
                    problem.timeLimitCpuMs(), problem.timeLimitWallMs(), problem.memoryLimitMiB(),
                    problem.language(), problem.environmentId(), samplesJson, materialJson, digest));
        }
        repository.insertContest(new ContestRow(contestId, command.name(), command.description(),
                command.startAt(), command.endAt(), PublishStatus.PUBLISHED, 1L, 0L,
                SettlementStatus.UNSETTLED, 1L, 0L, 0L, null, now, now));
        repository.insertProblems(rows);
        repository.insertFixtureAudit(contestId, "PUBLISH", command.actor(), now);
        outbox.deliverPending();
        return contestId;
    }

    public void rescheduleFixture(long contestId, Instant startAt, Instant endAt, String actor) {
        ContestRow contest = requireContest(contestId);
        Instant now = repository.now();
        if (contest.publishStatus() != PublishStatus.PUBLISHED || !now.isBefore(contest.startAt())) {
            throw new ContestRejectedException(Reason.SCHEDULE_INVALID, "开赛后或已撤销赛事不得改期。");
        }
        if (startAt == null || endAt == null || !startAt.isAfter(now) || !startAt.isBefore(endAt)) {
            throw new ContestRejectedException(Reason.SCHEDULE_INVALID, "新的开始时间必须在未来且早于结束时间。");
        }
        long revision = contest.configRevision() + 1;
        repository.updateSchedule(contestId, startAt, endAt, revision, now);
        repository.insertFixtureAudit(contestId, "RESCHEDULE", actor, now);
        for (RegistrationRow registration : repository.findRegistrations(contestId)) {
            outbox.enqueue("RESCHEDULED", registration.userId(), contestId, revision);
        }
        outbox.deliverPending();
    }

    public void cancelFixture(long contestId, String actor) {
        ContestRow contest = requireContest(contestId);
        Instant now = repository.now();
        if (contest.publishStatus() != PublishStatus.PUBLISHED || !now.isBefore(contest.startAt())) {
            throw new ContestRejectedException(Reason.WITHDRAWN, "仅开赛前已发布赛事可撤销发布。");
        }
        long revision = contest.configRevision() + 1;
        repository.updatePublishStatus(contestId, PublishStatus.WITHDRAWN, revision, now);
        repository.insertFixtureAudit(contestId, "CANCEL", actor, now);
        for (RegistrationRow registration : repository.findRegistrations(contestId)) {
            outbox.enqueue("CANCELLED", registration.userId(), contestId, revision);
        }
        outbox.deliverPending();
    }

    /** Idempotent registration; returns the existing registration on exact retry with no extra notice. */
    public RegistrationRow register(long contestId, long userId) {
        ContestRow contest = requireContest(contestId);
        Instant now = repository.now();
        var existing = repository.findRegistration(contestId, userId);
        if (existing.isPresent()) {
            return existing.get();
        }
        if (contest.publishStatus() == PublishStatus.WITHDRAWN) {
            throw new ContestRejectedException(Reason.WITHDRAWN, "赛事已撤销发布，不能报名。");
        }
        if (!ContestRules.canRegister(contest.publishStatus(), now, contest.startAt())) {
            throw new ContestRejectedException(Reason.REGISTRATION_CLOSED,
                    contest.publishStatus() != PublishStatus.PUBLISHED
                            ? "赛事未发布，不能报名。" : "报名已于开赛时间截止，不接受补报名。");
        }
        RegistrationRow registration = new RegistrationRow(repository.nextId(), contestId, userId,
                1L, "CONFIRMED", now);
        repository.insertRegistration(registration);
        repository.incrementRegistrationCount(contestId);
        outbox.enqueue("REGISTERED", userId, contestId, registration.revision());
        outbox.deliverPending();
        return registration;
    }

    public Page<ContestSummary> listContests(Long userId, String keyword, Instant from, Instant to,
                                             String status, String category, int pageNum, int pageSize) {
        if (pageNum < 1 || (pageSize != 10 && pageSize != 20 && pageSize != 50)) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "分页参数不合法。");
        }
        if (status != null && !status.isBlank() && !VALID_STATUSES.contains(status)) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "赛事状态筛选不合法。");
        }
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "开始时间区间必须 from < to。");
        }
        Instant now = repository.now();
        Set<Long> registeredContests = new HashSet<>();
        if (userId != null) {
            for (RegistrationRow registration : repository.findRegistrationsOfUser(userId)) {
                registeredContests.add(registration.contestId());
            }
        }
        List<ContestSummary> matched = new ArrayList<>();
        for (ContestRow contest : repository.findPublishedContests()) {
            TimeStatus timeStatus = ContestRules.timeStatus(now, contest.startAt(), contest.endAt());
            if (status != null && !status.isBlank() && !status.equals(timeStatus.name())) {
                continue;
            }
            if ("RECOMMENDED".equals(category) && timeStatus == TimeStatus.ENDED) {
                continue;
            }
            if ("HISTORY".equals(category) && timeStatus != TimeStatus.ENDED) {
                continue;
            }
            if (keyword != null && !keyword.isBlank()
                    && !contest.name().toLowerCase(java.util.Locale.ROOT)
                            .contains(keyword.strip().toLowerCase(java.util.Locale.ROOT))) {
                continue;
            }
            if (from != null && contest.startAt().isBefore(from)) {
                continue;
            }
            if (to != null && !contest.startAt().isBefore(to)) {
                continue;
            }
            matched.add(summary(contest, now, registeredContests.contains(contest.id()), Set.of()));
        }
        Comparator<ContestSummary> comparator = "RECOMMENDED".equals(category)
                ? Comparator.comparing(ContestSummary::startAt)
                        .thenComparing(ContestSummary::contestId)
                : "HISTORY".equals(category)
                        ? Comparator.comparing(ContestSummary::endAt).reversed()
                                .thenComparing(Comparator.comparing(ContestSummary::contestId).reversed())
                        : Comparator.comparing(ContestSummary::startAt).reversed()
                                .thenComparing(Comparator.comparing(ContestSummary::contestId).reversed());
        matched.sort(comparator);
        int total = matched.size();
        int start = Math.min((pageNum - 1) * pageSize, total);
        int end = Math.min(start + pageSize, total);
        return new Page<>(matched.subList(start, end), total, pageNum, pageSize);
    }

    public ContestSummary detail(long contestId, Long userId) {
        ContestRow contest = requireContest(contestId);
        if (contest.publishStatus() != PublishStatus.PUBLISHED) {
            if (userId == null || repository.findRegistration(contestId, userId).isEmpty()) {
                throw new ContestRejectedException(Reason.NOT_FOUND, "赛事不存在或不可访问。");
            }
        }
        Instant now = repository.now();
        boolean registered = userId != null && repository.findRegistration(contestId, userId).isPresent();
        ContestSummary summary = summary(contest, now, registered, Set.of());
        if (summary.timeStatus().equals("ENDED") && contest.publishStatus() == PublishStatus.PUBLISHED) {
            return new ContestSummary(summary.contestId(), summary.name(), summary.description(),
                    summary.startAt(), summary.endAt(), summary.timeStatus(), summary.publishStatus(),
                    summary.settlementStatus(), summary.registrationCount(), summary.registered(),
                    summary.actionLabel(), repository.findProblems(contestId).size());
        }
        // No problem count, title, version or snapshot reference before the contest ends.
        return new ContestSummary(summary.contestId(), summary.name(), summary.description(),
                summary.startAt(), summary.endAt(), summary.timeStatus(), summary.publishStatus(),
                summary.settlementStatus(), summary.registrationCount(), summary.registered(),
                summary.actionLabel(), null);
    }

    public Page<MyContestItem> myContests(long userId, String status, Instant from, Instant to,
                                          int pageNum, int pageSize) {
        if (pageNum < 1 || (pageSize != 10 && pageSize != 20 && pageSize != 50)) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "分页参数不合法。");
        }
        if (status != null && !status.isBlank() && !VALID_STATUSES.contains(status)) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "赛事状态筛选不合法。");
        }
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ContestRejectedException(Reason.INVALID_SUBMISSION, "开始时间区间必须 from < to。");
        }
        Instant now = repository.now();
        Map<Long, ContestRow> contests = repository.findRegistrationsOfUser(userId).stream()
                .map(RegistrationRow::contestId).distinct()
                .map(repository::findContest).flatMap(java.util.Optional::stream)
                .collect(Collectors.toMap(ContestRow::id, Function.identity()));
        for (ContestRow contest : contests.values()) {
            if (standings != null && contest.publishStatus() == PublishStatus.PUBLISHED
                    && ContestRules.timeStatus(now, contest.startAt(), contest.endAt()) == TimeStatus.ENDED) {
                // Materialise the authoritative settlement before showing a formal rank.
                standings.standings(contest.id());
            }
        }
        Map<Long, Integer> ranks = userRanks(userId);
        List<MyContestItem> items = new ArrayList<>();
        for (ContestRow contest : contests.values()) {
            TimeStatus timeStatus = ContestRules.timeStatus(now, contest.startAt(), contest.endAt());
            if (status != null && !status.isBlank() && !status.equals(timeStatus.name())) {
                continue;
            }
            if (from != null && contest.startAt().isBefore(from)) {
                continue;
            }
            if (to != null && !contest.startAt().isBefore(to)) {
                continue;
            }
            Integer rank = ranks.get(contest.id());
            String participation = rank == null ? "未参赛" : null;
            String notice = contest.publishStatus() == PublishStatus.WITHDRAWN ? "赛事已撤销发布" : null;
            items.add(new MyContestItem(summary(contest, now, true, Set.of()), participation, rank, notice));
        }
        items.sort(Comparator.comparing((MyContestItem item) -> item.contest().startAt()).reversed()
                .thenComparing(Comparator.comparing((MyContestItem item) -> item.contest().contestId()).reversed()));
        int total = items.size();
        int start = Math.min((pageNum - 1) * pageSize, total);
        int end = Math.min(start + pageSize, total);
        return new Page<>(items.subList(start, end), total, pageNum, pageSize);
    }

    /** Competition rank derived from persisted standing rows (1,1,3 tie semantics). */
    private Map<Long, Integer> userRanks(long userId) {
        var rows = repository.findStandingsOfUser(userId);
        Map<Long, Integer> ranks = new java.util.HashMap<>();
        for (ContestRepository.StandingRow row : rows) {
            List<ContestRepository.StandingRow> all = repository.findStandings(row.contestId());
            all.sort(Comparator.comparingInt(ContestRepository.StandingRow::solved).reversed()
                    .thenComparingLong(ContestRepository.StandingRow::penalty)
                    .thenComparingLong(ContestRepository.StandingRow::lastAcMs)
                    .thenComparingLong(ContestRepository.StandingRow::userId));
            int rank = 0;
            long prevSolved = -1;
            long prevPenalty = -1;
            long prevLast = -1;
            for (int i = 0; i < all.size(); i++) {
                var current = all.get(i);
                if (i == 0 || current.solved() != prevSolved || current.penalty() != prevPenalty
                        || current.lastAcMs() != prevLast) {
                    rank = i + 1;
                }
                if (current.userId() == userId) {
                    ranks.put(row.contestId(), rank);
                    break;
                }
                prevSolved = current.solved();
                prevPenalty = current.penalty();
                prevLast = current.lastAcMs();
            }
        }
        return ranks;
    }

    private ContestSummary summary(ContestRow contest, Instant now, boolean registered, Set<Long> ids) {
        TimeStatus timeStatus = ContestRules.timeStatus(now, contest.startAt(), contest.endAt());
        return new ContestSummary(Long.toString(contest.id()), contest.name(), contest.description(),
                contest.startAt().toString(), contest.endAt().toString(), timeStatus.name(),
                contest.publishStatus().name(), contest.settlementStatus().name(),
                contest.registrationCount(), registered,
                ContestRules.actionLabel(contest.publishStatus(), timeStatus,
                        contest.settlementStatus(), registered), null);
    }

    private ContestRow requireContest(long contestId) {
        return repository.findContest(contestId)
                .orElseThrow(() -> new ContestRejectedException(Reason.NOT_FOUND, "赛事不存在或不可访问。"));
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public record FixtureCommand(String name, String description, Instant startAt, Instant endAt,
                                 String actor, List<FixtureProblem> problems) { }

    public record FixtureProblem(int position, long problemId, long versionId, int problemNo,
                                 int versionNo, String title, String difficulty, List<String> tags,
                                 String statement, String inputDescription, String outputDescription,
                                 Integer timeLimitCpuMs, Integer timeLimitWallMs, Integer memoryLimitMiB,
                                 String language, String environmentId,
                                 List<ContestViews.SampleView> samples, ContestMaterial material) { }
}
