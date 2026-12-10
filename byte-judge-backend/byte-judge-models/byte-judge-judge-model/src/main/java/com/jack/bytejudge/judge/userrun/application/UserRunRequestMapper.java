package com.jack.bytejudge.judge.userrun.application;

import com.jack.bytejudge.judge.execution.domain.ResourceLimits;
import com.jack.bytejudge.judge.userrun.domain.InvalidUserRunRequestException;
import com.jack.bytejudge.judge.userrun.domain.UserRunRequest;
import com.jack.bytejudge.judge.userrun.interfaces.http.dto.UserRunRequestDto;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Strict reader with a 2 MiB body bound: user runs carry one custom input, not test data. */
public final class UserRunRequestMapper {
    public static final long MAX_BODY_BYTES = 2L * 1024 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    public UserRunRequest read(byte[] rawBody) {
        if (rawBody == null || rawBody.length == 0 || rawBody.length > MAX_BODY_BYTES) {
            throw new InvalidUserRunRequestException("A user-run body within 2 MiB is required.");
        }
        UserRunRequestDto body;
        try {
            body = JSON.readValue(rawBody, UserRunRequestDto.class);
        } catch (JacksonException invalid) {
            throw new InvalidUserRunRequestException("The user-run body could not be read.");
        }
        if (body == null || body.limits() == null) {
            throw new InvalidUserRunRequestException("Limits are required.");
        }
        byte[] source = decode(body.sourceBase64(), "sourceBase64");
        byte[] input = decode(body.inputBase64(), "inputBase64");
        if (source.length == 0) {
            throw new InvalidUserRunRequestException("The program must not be empty.");
        }
        if (source.length > 64 * 1024 || input.length > 64 * 1024) {
            throw new InvalidUserRunRequestException("Source and custom input are limited to 64 KiB.");
        }
        if (!utf8(source) || !utf8(input)) {
            throw new InvalidUserRunRequestException("Program and input must be valid UTF-8.");
        }
        ResourceLimits limits;
        try {
            limits = new ResourceLimits(body.limits().cpuTimeMs(), body.limits().wallTimeMs(),
                    body.limits().memoryMiB());
        } catch (IllegalArgumentException invalid) {
            throw new InvalidUserRunRequestException("Resource limits are out of range.");
        }
        return new UserRunRequest(body.runId(), body.environmentId(), limits, source, input);
    }

    private static byte[] decode(String value, String field) {
        if (value == null) {
            throw new InvalidUserRunRequestException(field + " is required.");
        }
        try {
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException invalid) {
            throw new InvalidUserRunRequestException(field + " is not valid base64.");
        }
    }

    private static boolean utf8(byte[] bytes) {
        try {
            java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes));
            return true;
        } catch (CharacterCodingException invalid) {
            return false;
        }
    }
}
