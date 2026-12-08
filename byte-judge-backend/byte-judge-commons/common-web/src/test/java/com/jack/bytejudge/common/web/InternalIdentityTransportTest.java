package com.jack.bytejudge.common.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InternalIdentityTransportTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String CREDENTIAL = "private-test-credential-0123456789";

    @Test
    void sharedProtocolCarriesCallerHeadersRequestDtoAndSafeIdentity() throws Exception {
        var request = new AtomicReference<HttpExchange>();
        var body = new AtomicReference<String>();
        var server = server(200,
                "{\"code\":0,\"data\":{\"userId\":\"123\",\"account\":\"admin\",\"role\":\"admin\"}}",
                exchange -> {
                    request.set(exchange);
                    body.set(new String(readAll(exchange), StandardCharsets.UTF_8));
                });
        try {
            var result = transport(server).verify("session-id", "/api/v1/admin/problems", "request-id");

            assertThat(result.status()).isEqualTo(200);
            assertThat(result.identity().userId()).isEqualTo("123");
            assertThat(result.identity().account()).isEqualTo("admin");
            assertThat(result.identity().role()).isEqualTo("admin");
            var exchange = request.get();
            assertThat(exchange.getRequestURI().getPath()).isEqualTo("/internal/v1/identity/verify");
            assertThat(exchange.getRequestMethod()).isEqualTo("POST");
            assertThat(exchange.getRequestHeaders().getFirst("X-Internal-Service")).isEqualTo("gateway");
            assertThat(exchange.getRequestHeaders().getFirst("X-Internal-Credential")).isEqualTo(CREDENTIAL);
            assertThat(exchange.getRequestHeaders().getFirst("X-Request-ID")).isEqualTo("request-id");
            assertThat(exchange.getRequestHeaders().getFirst("Cookie")).isNull();
            assertThat(exchange.getRequestHeaders().getFirst("Content-Type")).startsWith("application/json");
            assertThat(JSON.readTree(body.get()).path("sessionId").asText()).isEqualTo("session-id");
            assertThat(JSON.readTree(body.get()).path("path").asText()).isEqualTo("/api/v1/admin/problems");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectionStatusIsExposedWithoutAnIdentity() throws Exception {
        var server = server(403, "{}", exchange -> { });
        try {
            var result = transport(server).verify("session-id", "/api/v1/admin/problems", "request-id");
            assertThat(result.status()).isEqualTo(403);
            assertThat(result.identity()).isNull();
            assertThat(result.role()).isNull();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void malformedEnvelopeCannotAuthorizeRequest() throws Exception {
        var server = server(200, "{\"code\":1,\"data\":null}", exchange -> { });
        try {
            assertThatThrownBy(() -> transport(server).verify("session-id", "/api/v1/admin/problems",
                    "request-id")).isInstanceOf(IllegalStateException.class);
        } finally {
            server.stop(0);
        }
    }

    private static byte[] readAll(HttpExchange exchange) {
        try {
            return exchange.getRequestBody().readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private InternalIdentityTransport transport(HttpServer server) {
        var balancer = mock(LoadBalancerClient.class);
        when(balancer.choose("user")).thenReturn(new DefaultServiceInstance("one", "user", "127.0.0.1",
                server.getAddress().getPort(), false));
        return new InternalIdentityTransport(balancer, "user", "gateway", CREDENTIAL,
                Duration.ofSeconds(1), Duration.ofSeconds(2));
    }

    private HttpServer server(int status, String response, java.util.function.Consumer<HttpExchange> inspect)
            throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/identity/verify", exchange -> {
            inspect.accept(exchange);
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var output = exchange.getResponseBody()) {
                output.write(bytes);
            } catch (IOException ignored) {
                // The client closed before reading a rejected response.
            }
        });
        server.start();
        return server;
    }
}
