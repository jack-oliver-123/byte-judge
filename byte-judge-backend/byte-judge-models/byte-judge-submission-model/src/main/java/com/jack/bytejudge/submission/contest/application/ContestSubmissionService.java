package com.jack.bytejudge.submission.contest.application;

import com.jack.bytejudge.submission.contest.application.port.ContestMaterialClient;
import com.jack.bytejudge.submission.contest.application.port.ContestSubmissionRepository;
import com.jack.bytejudge.submission.contest.application.port.ContestSubmissionRepository.ContestSubmissionRow;
import com.jack.bytejudge.submission.contest.domain.ContestSubmissionRejectedException;
import com.jack.bytejudge.submission.submission.application.port.ExecutionMaterial;
import com.jack.bytejudge.submission.submission.application.port.JudgeSubmissionClient;
import com.jack.bytejudge.submission.submission.domain.RequestKeyConflictException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/**
 * Trusted contest admission: the contestId, registration-derived permission, frozen version and
 * acceptedAt come from server-side facts, never from the browser's practice submission body.
 */
public final class ContestSubmissionService {
    private static final int MAX_SOURCE_BYTES = 64 * 1024;
    private static final Set<String> VERDICTS = Set.of("AC", "WA", "CE", "TLE", "MLE", "RE", "OLE", "SE");

    private final ContestSubmissionRepository repository;
    private final ContestMaterialClient materials;
    private final JudgeSubmissionClient judge;

    public ContestSubmissionService(ContestSubmissionRepository repository,
                                    ContestMaterialClient materials, JudgeSubmissionClient judge) {
        this.repository = repository;
        this.materials = materials;
        this.judge = judge;
    }

    public AcceptResult accept(AcceptCommand command) {
        if (command.contestId() <= 0 || command.userId() <= 0 || command.problemId() <= 0
                || command.versionId() <= 0 || command.position() < 1 || command.position() > 20
                || !"JAVA_21".equals(command.language())
                || command.environmentId() == null || command.environmentId().isBlank()
                || command.sourceCode() == null
                || command.sourceCode().getBytes(StandardCharsets.UTF_8).length > MAX_SOURCE_BYTES
                || command.requestKey() == null || command.requestKey().isBlank()
                || command.requestKey().length() > 128
                || !"CONTEST".equals(command.scenario()) && !"POST_CONTEST".equals(command.scenario())) {
            throw reject("INVALID_SUBMISSION", "赛事提交载荷不合法。");
        }
        String dbScenario = "POST_CONTEST".equals(command.scenario()) ? "AFTER_CONTEST" : "CONTEST";
        String digest = digest(command, dbScenario);

        var previous = repository.findByRequestKey(command.userId(), command.requestKey());
        if (previous.isPresent()) {
            ContestSubmissionRow existing = previous.get();
            if (!digest.equals(existing.payloadDigest())) {
                throw new RequestKeyConflictException();
            }
            // BR-11: an exact retry of an already accepted request survives the end boundary.
            if (existing.contestId() != command.contestId()
                    || !dbScenario.equals(existing.scenario())) {
                throw reject("VERSION_CONFLICT", "相同请求标识已绑定到其他赛事或场景。");
            }
            return new AcceptResult(existing.id(), existing.createdAt(), existing.verifiedVersionId());
        }

        Instant acceptedAt = repository.serverTime(); // authoritative database clock
        if ("CONTEST".equals(dbScenario)) {
            if (command.startAt() == null || command.endAt() == null
                    || acceptedAt.isBefore(command.startAt()) || !acceptedAt.isBefore(command.endAt())) {
                throw reject("REGISTRATION_CLOSED", "正式提交受理区间为 [start, end)，当前已截止。");
            }
        } else if (command.endAt() == null || acceptedAt.isBefore(command.endAt())) {
            throw reject("PROBLEM_NOT_OPEN", "比赛尚未结束，不能提交赛后练习。");
        }

        ContestMaterialClient.ContestMaterial material;
        try {
            material = materials.fetch(command.contestId(), command.position(), command.versionId());
        } catch (RuntimeException unavailable) {
            throw reject("VERSION_CONFLICT", "赛事冻结赛题材料不可用。");
        }
        if (material.versionId() != command.versionId()
                || !material.language().equals(command.language())
                || !material.environmentId().equals(command.environmentId())
                || material.points() == null || material.points().isEmpty()) {
            throw reject("VERSION_CONFLICT", "赛事冻结版本、语言或环境不匹配。");
        }

        long id = repository.insert(new ContestSubmissionRow(0L, command.userId(), command.problemId(),
                command.versionId(), command.environmentId(), command.language(), command.sourceCode(),
                command.requestKey(), digest, dbScenario, command.contestId(), command.versionId(),
                command.environmentId(), "WAITING", null, 0L, acceptedAt));
        ExecutionMaterial execution = new ExecutionMaterial(material.versionId(),
                material.contentDigest(), material.language(), material.environmentId(),
                material.cpuTimeMs(), material.wallTimeMs(), material.memoryMiB(),
                material.validationProgramDigest(), material.validationProgramByteSize(),
                material.validationProgramBase64(),
                material.points().stream()
                        .map(p -> new ExecutionMaterial.Point(p.family(), p.caseOrder(),
                                p.inputBase64(), p.expectedOutputBase64())).toList());
        JudgeSubmissionClient.Verdict verdict = judge.execute(id, command.problemId(), execution,
                Base64.getEncoder().encodeToString(command.sourceCode().getBytes(StandardCharsets.UTF_8)));
        repository.complete(id, verdict.verdict(), verdict.diagnostics());
        return new AcceptResult(id, acceptedAt, material.versionId());
    }

    public Snapshot snapshot(long contestId) {
        List<ContestSubmissionRow> rows = repository.findOfficial(contestId);
        List<OfficialRow> official = new ArrayList<>();
        for (ContestSubmissionRow row : rows) {
            official.add(new OfficialRow(row.id(), row.userId(), row.problemId(),
                    row.verifiedVersionId(), row.createdAt(), row.scenario(), row.status(),
                    row.effectiveVerdict(), row.resultRevision()));
        }
        return new Snapshot(contestId, repository.serverTime(),
                official.size(), repository.sumResultRevision(contestId),
                repository.countActiveOfficial(contestId), official);
    }

    public boolean rejudge(long contestId, long submissionId, String verdict) {
        if (verdict == null || !VERDICTS.contains(verdict)) {
            throw reject("INVALID_SUBMISSION", "重判结果不合法。");
        }
        return repository.reviseOfficial(contestId, submissionId, verdict);
    }

    private static String digest(AcceptCommand c, String dbScenario) {
        String canonical = c.contestId() + "\u0000" + c.userId() + "\u0000" + c.problemId()
                + "\u0000" + c.versionId() + "\u0000" + c.position() + "\u0000" + dbScenario
                + "\u0000" + c.language() + "\u0000" + c.environmentId() + "\u0000"
                + c.requestKey() + "\u0000" + c.sourceCode();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static ContestSubmissionRejectedException reject(String reason, String message) {
        return new ContestSubmissionRejectedException(reason, message);
    }

    public record AcceptCommand(long contestId, long userId, long problemId, int position,
                                long versionId, String language, String environmentId,
                                String sourceCode, String requestKey, String scenario,
                                Instant startAt, Instant endAt) { }

    public record AcceptResult(long submissionId, Instant acceptedAt, long verifiedVersionId) { }

    public record OfficialRow(long submissionId, long userId, long problemId, long versionId,
                              Instant acceptedAt, String scenario, String status,
                              String effectiveVerdict, long resultRevision) { }

    public record Snapshot(long contestId, Instant serverTime, long admissionRevision,
                           long resultRevision, int activeCount, List<OfficialRow> submissions) { }
}
