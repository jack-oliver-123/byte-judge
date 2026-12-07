package com.jack.bytejudge.gateway.identity;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RestIdentityVerifierTest {
    @Test
    void gatewayEntryDecisionUsesOnlyTheRoleFactsItNeeds() throws Exception {
        var server = server(200, "{\"code\":0,\"data\":{\"role\":\"admin\"}}");
        try {
            var result = verifier(server).verify("session", "/api/v1/admin/users/me", "request");
            assertThat(result.status()).isEqualTo(200);
            assertThat(result.role()).isEqualTo("admin");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void unsupportedRoleCannotAuthorizeGatewayEntry() throws Exception {
        var server = server(200, "{\"code\":0,\"data\":{\"userId\":\"1\",\"account\":\"admin\",\"role\":\"root\"}}");
        try {
            assertThatThrownBy(() -> verifier(server).verify("session", "/api/v1/users/me", "request"))
                    .isInstanceOf(IllegalStateException.class);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void userServiceDecisionIsReturnedWithoutRole() throws Exception {
        for (int status : new int[]{401, 403, 503}) {
            var server = server(status, "{}");
            try {
                var result = verifier(server).verify("session", "/api/v1/users/me", "request");
                assertThat(result.status()).isEqualTo(status);
                assertThat(result.role()).isNull();
            } finally {
                server.stop(0);
            }
        }
    }

    private RestIdentityVerifier verifier(HttpServer server) {
        var balancer = mock(LoadBalancerClient.class);
        when(balancer.choose("user")).thenReturn(new DefaultServiceInstance("one", "user", "127.0.0.1",
                server.getAddress().getPort(), false));
        return new RestIdentityVerifier(balancer, "user", "gateway-test-credential-01234567890123456789",
                Duration.ofSeconds(1), Duration.ofSeconds(2));
    }

    private HttpServer server(int status, String body) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/identity/verify", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return server;
    }
}
