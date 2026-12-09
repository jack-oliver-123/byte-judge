package com.jack.bytejudge.judge.execution.application;

import com.jack.bytejudge.judge.execution.domain.ExecutionPayloadTooLargeException;
import com.jack.bytejudge.judge.execution.domain.ExecutionRequest;
import com.jack.bytejudge.judge.execution.domain.InvalidExecutionRequestException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The reader decides everything that can be decided before a sandbox is involved. These cases are the
 * shapes a caller can actually send — absent fields, unknown fields, mismatched digests, binary test
 * data — and each one must be refused with a reason instead of being coerced into a runnable request.
 */
class ExecutionRequestMapperTest {

    private static final String DIGEST = "a".repeat(64);
    private static final String SOURCE = "class Main { }";

    private final ExecutionRequestMapper mapper = new ExecutionRequestMapper(1024 * 1024);

    @Test
    void aCompleteRequestIsMappedWithItsPointsInOrder() {
        ExecutionRequest request = mapper.read(utf8(singlePointBody()));

        assertThat(request.roundId()).isEqualTo("42");
        assertThat(request.problemId()).isEqualTo("1000");
        assertThat(request.draftRevision()).isEqualTo(7);
        assertThat(request.language()).isEqualTo(ExecutionRequest.JAVA_21);
        assertThat(request.environmentId()).isEqualTo("java21-test");
        assertThat(request.limits().cpuTimeMs()).isEqualTo(2000);
        assertThat(request.program().utf8Source()).isEqualTo(SOURCE);
        assertThat(request.points()).hasSize(1);
        assertThat(request.points().get(0).inputCaseNo()).isEqualTo(3);
        assertThat(request.points().get(0).expectedOutputCaseNo()).isEqualTo(4);
        assertThat(new String(request.points().get(0).input(), StandardCharsets.UTF_8))
                .isEqualTo("1 2\n");
    }

    @Test
    void anEmptyOrUnreadableBodyIsRefused() {
        assertThatThrownBy(() -> mapper.read(new byte[0]))
                .isInstanceOf(InvalidExecutionRequestException.class);
        assertThatThrownBy(() -> mapper.read(utf8("{not json")))
                .isInstanceOf(InvalidExecutionRequestException.class);
    }

    @Test
    void unknownFieldsAndTrailingContentAreRefused() {
        assertThatThrownBy(() -> mapper.read(utf8(singlePointBody()
                .replace("\"roundId\":\"42\",", "\"roundId\":\"42\",\"unexpected\":1,"))))
                .isInstanceOf(InvalidExecutionRequestException.class);
        assertThatThrownBy(() -> mapper.read(utf8(singlePointBody() + "{}")))
                .isInstanceOf(InvalidExecutionRequestException.class);
    }

    @Test
    void onlyJava21IsAccepted() {
        assertThatThrownBy(() -> mapper.read(utf8(singlePointBody()
                .replace("JAVA_21", "JAVA_8"))))
                .isInstanceOf(InvalidExecutionRequestException.class)
                .hasMessageContaining("JAVA_21");
        assertThatThrownBy(() -> mapper.read(utf8(singlePointBody()
                .replace("\"language\":\"JAVA_21\",", ""))))
                .isInstanceOf(InvalidExecutionRequestException.class);
    }

    @Test
    void limitsMustBePresentAndInsideTheFrozenRanges() {
        assertThatThrownBy(() -> mapper.read(utf8(singlePointBody().replace(
                "\"limits\":{\"cpuTimeMs\":2000,\"wallTimeMs\":5000,\"memoryMiB\":512},", ""))))
                .isInstanceOf(InvalidExecutionRequestException.class);
        assertThatThrownBy(() -> mapper.read(utf8(singlePointBody()
                .replace("\"cpuTimeMs\":2000", "\"cpuTimeMs\":10"))))
                .isInstanceOf(InvalidExecutionRequestException.class);
        assertThatThrownBy(() -> mapper.read(utf8(singlePointBody()
                .replace("\"memoryMiB\":512", "\"memoryMiB\":4096"))))
                .isInstanceOf(InvalidExecutionRequestException.class);
        assertThatThrownBy(() -> mapper.read(utf8(singlePointBody()
                .replace("\"wallTimeMs\":5000", "\"wallTimeMs\":1000"))))
                .isInstanceOf(InvalidExecutionRequestException.class);
    }

    @Test
    void aProgramThatDoesNotMatchItsDeclaredDigestIsRefused() {
        // Same length as SOURCE, so only the digest can catch the substitution.
        String body = singlePointBody().replace(
                "\"sourceBase64\":\"" + base64(utf8(SOURCE)) + "\"",
                "\"sourceBase64\":\"" + base64(utf8("class Main {x}")) + "\"");

        assertThatThrownBy(() -> mapper.read(utf8(body)))
                .isInstanceOf(InvalidExecutionRequestException.class)
                .hasMessageContaining("contentDigest");
    }

    @Test
    void aProgramThatDoesNotMatchItsDeclaredSizeIsRefused() {
        assertThatThrownBy(() -> mapper.read(utf8(singlePointBody()
                .replace("\"byteSize\":14", "\"byteSize\":15"))))
                .isInstanceOf(InvalidExecutionRequestException.class)
                .hasMessageContaining("byteSize");
    }

    @Test
    void anEmptyProgramIsRefused() {
        String body = singlePointBody()
                .replace("\"sourceBase64\":\"" + base64(utf8(SOURCE)) + "\"", "\"sourceBase64\":\"\"")
                .replace("\"byteSize\":14", "\"byteSize\":0");

        assertThatThrownBy(() -> mapper.read(utf8(body)))
                .isInstanceOf(InvalidExecutionRequestException.class)
                .hasMessageContaining("must not be empty");
    }

    @Test
    void aProgramThatIsNotUtf8IsRefused() {
        byte[] invalid = {(byte) 0xFF, (byte) 0xFE};
        String body = singlePointBody()
                .replace("\"sourceBase64\":\"" + base64(utf8(SOURCE)) + "\"",
                        "\"sourceBase64\":\"" + base64(invalid) + "\"")
                .replace("\"byteSize\":14", "\"byteSize\":2")
                .replace(sha256(utf8(SOURCE)), sha256(invalid));

        assertThatThrownBy(() -> mapper.read(utf8(body)))
                .isInstanceOf(InvalidExecutionRequestException.class)
                .hasMessageContaining("UTF-8");
    }

    @Test
    void stdinThatIsNotUtf8IsRefusedRatherThanReplaced() {
        byte[] invalid = {(byte) 0xFF, (byte) 0x00, (byte) 0xFE};
        String body = singlePointBody().replace(
                "\"inputBase64\":\"" + base64(utf8("1 2\n")) + "\"",
                "\"inputBase64\":\"" + base64(invalid) + "\"");

        assertThatThrownBy(() -> mapper.read(utf8(body)))
                .isInstanceOf(InvalidExecutionRequestException.class)
                .hasMessageContaining("valid UTF-8");
    }

    @Test
    void invalidBase64IsRefused() {
        String body = singlePointBody().replace(
                "\"inputBase64\":\"" + base64(utf8("1 2\n")) + "\"",
                "\"inputBase64\":\"not base64!\"");

        assertThatThrownBy(() -> mapper.read(utf8(body)))
                .isInstanceOf(InvalidExecutionRequestException.class)
                .hasMessageContaining("base64");
    }

    @Test
    void aFrozenCaseNumberCannotBeUsedTwice() {
        String twoPoints = "[" + singlePoint() + ",{\"pointNo\":2,\"family\":\"HIDDEN\","
                + "\"caseOrder\":2,\"inputCaseNo\":3,\"expectedOutputCaseNo\":5,"
                + "\"inputBase64\":\"\",\"expectedOutputBase64\":\"\"}]";

        assertThatThrownBy(() -> mapper.read(utf8(bodyWith(twoPoints))))
                .isInstanceOf(InvalidExecutionRequestException.class)
                .hasMessageContaining("used twice");
    }

    @Test
    void aPointNeedsTwoDistinctCaseNumbers() {
        assertThatThrownBy(() -> mapper.read(utf8(singlePointBody()
                .replace("\"expectedOutputCaseNo\":4", "\"expectedOutputCaseNo\":3"))))
                .isInstanceOf(InvalidExecutionRequestException.class)
                .hasMessageContaining("two distinct");
    }

    @Test
    void pointNumbersMustCountUpFromOne() {
        assertThatThrownBy(() -> mapper.read(utf8(singlePointBody()
                .replace("\"pointNo\":1", "\"pointNo\":2"))))
                .isInstanceOf(InvalidExecutionRequestException.class)
                .hasMessageContaining("pointNo");
    }

    @Test
    void aBodyOverTheConfiguredBoundIsPayloadTooLarge() {
        ExecutionRequestMapper small = new ExecutionRequestMapper(16);

        assertThatThrownBy(() -> small.read(utf8(singlePointBody())))
                .isInstanceOf(ExecutionPayloadTooLargeException.class);
    }

    private static String singlePointBody() {
        return bodyWith("[" + singlePoint() + "]");
    }

    private static String singlePoint() {
        return """
                {"pointNo":1,"family":"SAMPLE","caseOrder":1,"inputCaseNo":3,
                 "expectedOutputCaseNo":4,"inputBase64":"%s","expectedOutputBase64":"%s"}
                """.formatted(base64(utf8("1 2\n")), base64(utf8("3\n")));
    }

    private static String bodyWith(String pointsJson) {
        return """
                {"roundId":"42","problemId":"1000","draftRevision":7,"contentDigest":"%s",
                 "language":"JAVA_21","environmentId":"java21-test",
                 "limits":{"cpuTimeMs":2000,"wallTimeMs":5000,"memoryMiB":512},
                 "program":{"contentDigest":"%s","byteSize":14,"sourceBase64":"%s"},
                 "points":%s}
                """.formatted(DIGEST, sha256(utf8(SOURCE)), base64(utf8(SOURCE)), pointsJson);
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static String base64(byte[] value) {
        return Base64.getEncoder().encodeToString(value);
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
