package com.jack.bytejudge.judge.execution.application;

import com.jack.bytejudge.judge.execution.domain.ExecutionPayloadTooLargeException;
import com.jack.bytejudge.judge.execution.domain.ExecutionPoint;
import com.jack.bytejudge.judge.execution.domain.ExecutionRequest;
import com.jack.bytejudge.judge.execution.domain.InvalidExecutionRequestException;
import com.jack.bytejudge.judge.execution.domain.ProgramSource;
import com.jack.bytejudge.judge.execution.domain.ResourceLimits;
import com.jack.bytejudge.judge.execution.interfaces.http.dto.ExecutionRequestDto;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads and validates one execution request. Everything that can be decided before touching a
 * sandbox is decided here, so an unacceptable request never occupies a compile pool slot.
 *
 * <p>The reader is strict on purpose: unknown fields, duplicate keys, trailing content and scalar
 * coercions are rejected, and a declared {@code contentDigest}/{@code byteSize} must match the bytes
 * that were actually sent. The judge will not run content it cannot identify.
 */
public final class ExecutionRequestMapper {

    /** FR-12: sample and hidden data together hold at most 20 groups. */
    public static final int MAX_POINTS = 20;
    /** BR-05: one test-data file is at most 1 MiB. */
    public static final long MAX_FIELD_BYTES = 1_048_576L;
    private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern DECIMAL_ID = Pattern.compile("[0-9]{1,19}");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    private final long maxBodyBytes;

    public ExecutionRequestMapper(long maxBodyBytes) {
        if (maxBodyBytes <= 0) {
            throw new IllegalArgumentException("The request body bound must be positive.");
        }
        this.maxBodyBytes = maxBodyBytes;
    }

    public ExecutionRequest read(byte[] rawBody) {
        if (rawBody == null || rawBody.length == 0) {
            throw new InvalidExecutionRequestException("An execution request body is required.");
        }
        if (rawBody.length > maxBodyBytes) {
            throw new ExecutionPayloadTooLargeException("The execution request body is too large.");
        }
        ExecutionRequestDto body;
        try {
            body = JSON.readValue(rawBody, ExecutionRequestDto.class);
        } catch (JacksonException invalid) {
            throw new InvalidExecutionRequestException("The execution request body could not be read.");
        }
        if (body == null) {
            throw new InvalidExecutionRequestException("An execution request object is required.");
        }
        return toDomain(body);
    }

    private ExecutionRequest toDomain(ExecutionRequestDto body) {
        String roundId = requireDecimalId(body.roundId(), "roundId");
        String problemId = requireDecimalId(body.problemId(), "problemId");
        if (body.draftRevision() == null || body.draftRevision() < 0) {
            throw new InvalidExecutionRequestException("draftRevision must not be negative.");
        }
        String contentDigest = requireDigest(body.contentDigest(), "contentDigest");
        if (!ExecutionRequest.JAVA_21.equals(body.language())) {
            throw new InvalidExecutionRequestException("Only JAVA_21 validation is supported.");
        }
        String environmentId = requireText(body.environmentId(), "environmentId", 64);
        ResourceLimits limits = limits(body.limits());
        ProgramSource program = program(body.program());
        List<ExecutionPoint> points = points(body.points());
        return new ExecutionRequest(roundId, problemId, body.draftRevision(), contentDigest,
                body.language(), environmentId, limits, program, points);
    }

    private static ResourceLimits limits(ExecutionRequestDto.LimitsDto limits) {
        if (limits == null || limits.cpuTimeMs() == null || limits.wallTimeMs() == null
                || limits.memoryMiB() == null) {
            throw new InvalidExecutionRequestException(
                    "limits.cpuTimeMs, limits.wallTimeMs and limits.memoryMiB are required.");
        }
        try {
            return new ResourceLimits(limits.cpuTimeMs(), limits.wallTimeMs(), limits.memoryMiB());
        } catch (IllegalArgumentException outOfRange) {
            throw new InvalidExecutionRequestException(outOfRange.getMessage());
        }
    }

    private static ProgramSource program(ExecutionRequestDto.ProgramDto program) {
        if (program == null) {
            throw new InvalidExecutionRequestException("A validation program is required.");
        }
        byte[] source = decode(program.sourceBase64(), "program.sourceBase64");
        if (source.length == 0) {
            throw new InvalidExecutionRequestException("The validation program must not be empty.");
        }
        if (!isUtf8(source)) {
            throw new InvalidExecutionRequestException("The validation program must be valid UTF-8.");
        }
        verifyIdentity(source, program.byteSize(), program.contentDigest(), "program");
        return new ProgramSource(source);
    }

    private static List<ExecutionPoint> points(List<ExecutionRequestDto.PointDto> points) {
        if (points == null || points.isEmpty()) {
            throw new InvalidExecutionRequestException("At least one test point is required.");
        }
        if (points.size() > MAX_POINTS) {
            throw new InvalidExecutionRequestException("At most " + MAX_POINTS + " test points are allowed.");
        }
        List<ExecutionPoint> mapped = new ArrayList<>(points.size());
        Set<Integer> caseNumbers = new HashSet<>();
        for (int index = 0; index < points.size(); index++) {
            ExecutionRequestDto.PointDto point = points.get(index);
            if (point == null) {
                throw new InvalidExecutionRequestException("A test point entry is missing.");
            }
            if (point.pointNo() == null || point.pointNo() != index + 1) {
                throw new InvalidExecutionRequestException(
                        "pointNo must count up from 1 in request order.");
            }
            String family = requireText(point.family(), "points[].family", 16);
            if (!"SAMPLE".equals(family) && !"HIDDEN".equals(family)) {
                throw new InvalidExecutionRequestException("points[].family must be SAMPLE or HIDDEN.");
            }
            int caseOrder = requireRange(point.caseOrder(), "points[].caseOrder", 1, 20);
            int inputCaseNo = requireRange(point.inputCaseNo(), "points[].inputCaseNo", 1, Integer.MAX_VALUE);
            int expectedOutputCaseNo = requireRange(point.expectedOutputCaseNo(),
                    "points[].expectedOutputCaseNo", 1, Integer.MAX_VALUE);
            if (inputCaseNo == expectedOutputCaseNo) {
                throw new InvalidExecutionRequestException(
                        "A test point needs two distinct frozen case numbers.");
            }
            if (!caseNumbers.add(inputCaseNo) || !caseNumbers.add(expectedOutputCaseNo)) {
                throw new InvalidExecutionRequestException("A frozen case number is used twice.");
            }
            byte[] input = decode(point.inputBase64(), "points[].inputBase64");
            if (!isUtf8(input)) {
                // go-judge takes stdin as a JSON string; replacing bytes with U+FFFD would change the data.
                throw new InvalidExecutionRequestException(
                        "points[].inputBase64 must decode to valid UTF-8.");
            }
            byte[] expectedOutput = decode(point.expectedOutputBase64(), "points[].expectedOutputBase64");
            mapped.add(new ExecutionPoint(point.pointNo(), family, caseOrder, inputCaseNo,
                    expectedOutputCaseNo, input, expectedOutput));
        }
        return mapped;
    }

    private static byte[] decode(String base64, String field) {
        if (base64 == null) {
            throw new InvalidExecutionRequestException(field + " is required.");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException invalid) {
            throw new InvalidExecutionRequestException(field + " is not valid base64.");
        }
        if (decoded.length > MAX_FIELD_BYTES) {
            throw new ExecutionPayloadTooLargeException(field + " exceeds the 1 MiB file bound.");
        }
        return decoded;
    }

    private static void verifyIdentity(byte[] bytes, Long declaredSize, String declaredDigest,
                                       String field) {
        if (declaredSize != null && declaredSize != bytes.length) {
            throw new InvalidExecutionRequestException(
                    field + ".byteSize does not match the decoded content.");
        }
        if (declaredDigest != null && !declaredDigest.equals(sha256(bytes))) {
            throw new InvalidExecutionRequestException(
                    field + ".contentDigest does not match the decoded content.");
        }
    }

    private static String requireDecimalId(String value, String field) {
        if (value == null || !DECIMAL_ID.matcher(value).matches()) {
            throw new InvalidExecutionRequestException(field + " must be a decimal identifier.");
        }
        return value;
    }

    private static String requireDigest(String value, String field) {
        if (value == null || !DIGEST.matcher(value).matches()) {
            throw new InvalidExecutionRequestException(
                    field + " must be 64 lowercase hexadecimal characters.");
        }
        return value;
    }

    private static String requireText(String value, String field, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength) {
            throw new InvalidExecutionRequestException(field + " is required.");
        }
        return value;
    }

    private static int requireRange(Integer value, String field, int min, int max) {
        if (value == null || value < min || value > max) {
            throw new InvalidExecutionRequestException(field + " is outside the accepted range.");
        }
        return value;
    }

    private static boolean isUtf8(byte[] bytes) {
        try {
            StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes));
            return true;
        } catch (CharacterCodingException malformed) {
            return false;
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable in this runtime.");
        }
    }
}
