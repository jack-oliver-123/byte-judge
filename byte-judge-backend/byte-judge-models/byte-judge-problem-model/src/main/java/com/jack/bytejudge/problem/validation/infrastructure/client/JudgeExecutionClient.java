package com.jack.bytejudge.problem.validation.infrastructure.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

/**
 * HTTP adapter for the judge service's internal execution endpoint, built the same way as the
 * existing internal call to the user service: a freshly resolved service instance per call, a
 * private service credential on fixed headers, bounded timeouts, and no retry.
 *
 * <p>Request and response bodies are handled as raw bytes and decoded with a private mapper, so an
 * answer that is not the agreed JSON becomes a {@link JudgeExecutionException} carrying the status
 * instead of being coerced into an empty result. The read timeout covers the whole execution, which
 * is why it is configured in the hundreds of seconds.
 */
public final class JudgeExecutionClient {

    public static final String EXECUTION_PATH = "/internal/v1/executions";
    private static final String CALLER_HEADER = "X-Internal-Service";
    private static final String CREDENTIAL_HEADER = "X-Internal-Credential";
    private static final String REQUEST_ID_HEADER = "X-Request-ID";
    private static final MediaType JSON = MediaType.APPLICATION_JSON;

    private final LoadBalancerClient loadBalancer;
    private final String serviceId;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public JudgeExecutionClient(LoadBalancerClient loadBalancer, JudgeProperties properties,
                                String caller, String credential) {
        this(loadBalancer, properties, caller, credential, JsonMapper.builder().build());
    }

    JudgeExecutionClient(LoadBalancerClient loadBalancer, JudgeProperties properties, String caller,
                         String credential, ObjectMapper objectMapper) {
        this.loadBalancer = Objects.requireNonNull(loadBalancer, "loadBalancer");
        this.serviceId = Objects.requireNonNull(properties, "properties").serviceId();
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        if (caller == null || caller.isBlank()) {
            throw new IllegalStateException("The judge caller identity is required.");
        }
        if (credential == null || credential.length() < 32 || credential.contains("${")) {
            throw new IllegalStateException(
                    "byte-judge.judge.credential must be at least 32 characters and resolved by the"
                            + " deployment.");
        }
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .defaultHeader(CALLER_HEADER, caller)
                .defaultHeader(CREDENTIAL_HEADER, credential)
                .build();
    }

    /**
     * Posts one execution and returns the decoded result.
     *
     * @throws JudgeExecutionException when no instance is available, the call fails, the judge
     *                                 answers non-2xx, or the answer is not the agreed contract
     */
    public JudgeExecutionResponse execute(JudgeExecutionRequest request, String requestId) {
        ServiceInstance instance = loadBalancer.choose(serviceId);
        if (instance == null) {
            throw new JudgeExecutionException(JudgeExecutionException.NO_HTTP_STATUS,
                    "No judge service instance is available.", null);
        }
        URI endpoint = instance.getUri().resolve(EXECUTION_PATH);
        byte[] body = encode(request);
        RawResponse response = exchange(endpoint, body, requestId);
        if (!response.isSuccessful()) {
            throw new JudgeExecutionException(response.status(),
                    "The judge rejected the execution request.", null);
        }
        Envelope envelope = decode(response.body());
        if (envelope.code() != 0 || envelope.data() == null) {
            throw new JudgeExecutionException(response.status(),
                    "The judge reported an unsuccessful execution response.", null);
        }
        return envelope.data();
    }

    private RawResponse exchange(URI endpoint, byte[] body, String requestId) {
        try {
            return restClient.post()
                    .uri(endpoint)
                    .contentType(JSON)
                    .header(REQUEST_ID_HEADER, requestId == null || requestId.isBlank()
                            ? UUID.randomUUID().toString() : requestId)
                    .body(body)
                    .exchange((clientRequest, clientResponse) -> {
                        byte[] responseBody = clientResponse.bodyTo(byte[].class);
                        return new RawResponse(clientResponse.getStatusCode().value(),
                                responseBody == null ? new byte[0] : responseBody);
                    });
        } catch (ResourceAccessException unreachable) {
            throw new JudgeExecutionException(JudgeExecutionException.NO_HTTP_STATUS,
                    "The judge service could not be reached.", unreachable);
        }
    }

    private byte[] encode(JudgeExecutionRequest request) {
        try {
            return objectMapper.writeValueAsBytes(request);
        } catch (JacksonException unserializable) {
            throw new JudgeExecutionException(JudgeExecutionException.NO_HTTP_STATUS,
                    "The execution request could not be serialized.", unserializable);
        }
    }

    private Envelope decode(byte[] body) {
        Envelope envelope;
        try {
            envelope = objectMapper.readValue(body, Envelope.class);
        } catch (JacksonException undecodable) {
            throw new JudgeExecutionException(JudgeExecutionException.NO_HTTP_STATUS,
                    "The judge response could not be decoded.", undecodable);
        }
        if (envelope == null) {
            throw new JudgeExecutionException(JudgeExecutionException.NO_HTTP_STATUS,
                    "The judge response was empty.", null);
        }
        return envelope;
    }

    /** The shared response envelope: only {@code code} and {@code data} carry meaning here. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Envelope(int code, JudgeExecutionResponse data) {
    }

    private record RawResponse(int status, byte[] body) {

        boolean isSuccessful() {
            return status >= 200 && status < 300;
        }
    }
}
