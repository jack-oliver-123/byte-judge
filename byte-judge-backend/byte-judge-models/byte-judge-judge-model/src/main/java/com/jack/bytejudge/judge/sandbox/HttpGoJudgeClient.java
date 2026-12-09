package com.jack.bytejudge.judge.sandbox;

import com.jack.bytejudge.judge.sandbox.protocol.Cmd;
import com.jack.bytejudge.judge.sandbox.protocol.GoJudgeVersion;
import com.jack.bytejudge.judge.sandbox.protocol.RunRequest;
import com.jack.bytejudge.judge.sandbox.protocol.RunResult;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * HTTP adapter over the go-judge protocol the Java 21 prototype exercised: {@code GET /version},
 * {@code POST /run} and {@code GET|DELETE /file/{fileId}}.
 *
 * <p>Response bodies are read as raw bytes and decoded here with a private mapper, so a sandbox that
 * answers with anything other than the agreed JSON becomes a {@link SandboxException} carrying the
 * raw excerpt, instead of being coerced into an empty list or a zero measurement. The request body
 * is serialized to UTF-8 bytes before it is handed to {@link RestClient}, so neither the payload
 * shape nor the charset depends on how the application's own mapper is configured.
 *
 * <p>No call is retried. The prototype retried cgroup {@code Internal Error} answers around
 * {@code /run}; that belongs to the caller that can judge whether a repeat is safe.
 */
public final class HttpGoJudgeClient implements GoJudgeClient {

    private static final String VERSION_PATH = "/version";
    private static final String RUN_PATH = "/run";
    private static final String FILE_PATH = "/file/{fileId}";
    private static final MediaType JSON = MediaType.APPLICATION_JSON;
    private static final byte[] EMPTY_BODY = new byte[0];

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    /**
     * Creates a client for the sandbox at {@code baseUrl}. Nothing is connected here: the judge
     * service starts without a sandbox and the first real call fails with {@link SandboxException}.
     *
     * @param baseUrl the sandbox root, for example {@code http://127.0.0.1:5050}
     * @param connectTimeout how long to wait for the TCP connection
     * @param readTimeout how long to wait for a response; must exceed the largest {@code clockLimit}
     */
    public HttpGoJudgeClient(URI baseUrl, Duration connectTimeout, Duration readTimeout) {
        this(baseUrl, connectTimeout, readTimeout, JsonMapper.builder().build());
    }

    HttpGoJudgeClient(URI baseUrl, Duration connectTimeout, Duration readTimeout, ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        Objects.requireNonNull(baseUrl, "baseUrl");
        requirePositive(connectTimeout, "connectTimeout");
        requirePositive(readTimeout, "readTimeout");
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl.toString())
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public GoJudgeVersion version() {
        RawResponse response = exchange(SandboxException.Stage.VERSION,
                restClient.get().uri(VERSION_PATH));
        return decode(SandboxException.Stage.VERSION, response, GoJudgeVersion.class);
    }

    @Override
    public List<RunResult> run(List<Cmd> commands) {
        Objects.requireNonNull(commands, "commands");
        if (commands.isEmpty()) {
            throw new IllegalArgumentException("A go-judge run needs at least one command");
        }
        List<Cmd> snapshot = List.copyOf(commands);
        byte[] body = encode(SandboxException.Stage.RUN,
                new RunRequest(UUID.randomUUID().toString(), snapshot));
        RawResponse response = exchange(SandboxException.Stage.RUN,
                restClient.post().uri(RUN_PATH).contentType(JSON).body(body));
        RunResult[] results = decode(SandboxException.Stage.RUN, response, RunResult[].class);
        if (results.length != snapshot.size()) {
            throw new SandboxException(SandboxException.Stage.RUN, response.status(),
                    "expected " + snapshot.size() + " result(s) but received " + results.length,
                    response.snippet(), null);
        }
        for (RunResult result : results) {
            if (result == null) {
                throw new SandboxException(SandboxException.Stage.RUN, response.status(),
                        "a result entry is null", response.snippet(), null);
            }
        }
        return List.of(results);
    }

    @Override
    public byte[] fetchFile(String fileId) {
        String cachedFileId = requireFileId(fileId);
        RawResponse response = exchange(SandboxException.Stage.FETCH_FILE,
                restClient.get().uri(FILE_PATH, cachedFileId));
        if (!response.isSuccessful()) {
            throw new SandboxException(SandboxException.Stage.FETCH_FILE, response.status(),
                    "the sandbox rejected the file read", response.snippet(), null);
        }
        return response.body();
    }

    @Override
    public void deleteFile(String fileId) {
        String cachedFileId = requireFileId(fileId);
        RawResponse response = exchange(SandboxException.Stage.DELETE_FILE,
                restClient.delete().uri(FILE_PATH, cachedFileId));
        if (!response.isSuccessful()) {
            throw new SandboxException(SandboxException.Stage.DELETE_FILE, response.status(),
                    "the sandbox rejected the file delete", response.snippet(), null);
        }
    }

    private RawResponse exchange(SandboxException.Stage stage, RestClient.RequestHeadersSpec<?> request) {
        try {
            return request.exchange((clientRequest, clientResponse) -> {
                byte[] body = clientResponse.bodyTo(byte[].class);
                return new RawResponse(clientResponse.getStatusCode().value(),
                        body == null ? EMPTY_BODY : body);
            });
        } catch (ResourceAccessException unreachable) {
            throw new SandboxException(stage, SandboxException.NO_HTTP_STATUS, "the sandbox is unreachable",
                    unreachable.getMessage(), unreachable);
        }
    }

    private <T> T decode(SandboxException.Stage stage, RawResponse response, Class<T> type) {
        if (!response.isSuccessful()) {
            throw new SandboxException(stage, response.status(),
                    "the sandbox rejected the request", response.snippet(), null);
        }
        T decoded;
        try {
            decoded = objectMapper.readValue(response.body(), type);
        } catch (JacksonException undecodable) {
            throw new SandboxException(stage, response.status(),
                    "the response body could not be decoded", response.snippet(), undecodable);
        }
        if (decoded == null) {
            throw new SandboxException(stage, response.status(),
                    "the response body was empty", response.snippet(), null);
        }
        return decoded;
    }

    private byte[] encode(SandboxException.Stage stage, RunRequest request) {
        try {
            return objectMapper.writeValueAsString(request).getBytes(StandardCharsets.UTF_8);
        } catch (JacksonException unserializable) {
            throw new SandboxException(stage, SandboxException.NO_HTTP_STATUS,
                    "the request body could not be serialized", unserializable.getMessage(), unserializable);
        }
    }

    private static String requireFileId(String fileId) {
        if (fileId == null || fileId.isBlank()) {
            throw new IllegalArgumentException("A cached file identifier must not be blank");
        }
        return fileId;
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }

    /** The status and raw bytes of one sandbox answer, before any decoding. */
    private record RawResponse(int status, byte[] body) {

        boolean isSuccessful() {
            return status >= 200 && status < 300;
        }

        String snippet() {
            return SandboxException.snippet(new String(body, StandardCharsets.UTF_8));
        }
    }
}
