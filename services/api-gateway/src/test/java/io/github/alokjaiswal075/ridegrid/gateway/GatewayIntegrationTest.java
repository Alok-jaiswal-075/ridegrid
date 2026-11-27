package io.github.alokjaiswal075.ridegrid.gateway;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

/**
 * Base for the gateway ITs: the real gateway on a random port, five stub services behind it, a stub JWKS and a Redis
 * container for the rate limits. They live for the whole run, so every IT class shares one Spring context.
 * Metrics and tracing are on as in production (Spring Boot's test support switches both off unless asked).
 */
@AutoConfigureMetrics
@AutoConfigureTracing
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(GatewayIntegrationTest.TestRoutes.class)
abstract class GatewayIntegrationTest {

    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

    static {
        REDIS.start();
    }

    static final Map<String, StubBackend> BACKENDS = Map.of(
            "identity", StubBackend.start("identity"),
            "driver", StubBackend.start("driver"),
            "trip", StubBackend.start("trip"),
            "dispatch", StubBackend.start("dispatch"),
            "notification", StubBackend.start("notification"));

    static final UUID RIDER_ID = UUID.fromString("6b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e");

    @DynamicPropertySource
    static void gatewayProperties(DynamicPropertyRegistry registry) {
        BACKENDS.forEach((name, backend) -> registry.add(name.toUpperCase() + "_URL", backend::url));
        registry.add("ridegrid.security.jwks-uri", TestTokens::jwksUrl);
        registry.add("management.server.port", () -> "0");
    }

    /** An extra route to a port nobody listens on, standing in for a service that is down. */
    @TestConfiguration(proxyBeanMethods = false)
    static class TestRoutes {

        @Bean
        RouteLocator unreachableRoute(RouteLocatorBuilder routes) throws IOException {
            int closedPort;
            try (ServerSocket socket = new ServerSocket(0)) {
                closedPort = socket.getLocalPort();
            }
            String uri = "http://localhost:" + closedPort;
            return routes.routes().route("unreachable", route -> route.path("/api/unreachable/**").uri(uri)).build();
        }
    }

    @LocalServerPort
    int port;

    @LocalManagementPort
    int managementPort;

    final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void forgetEarlierRequests() {
        BACKENDS.values().forEach(StubBackend::forget);
    }

    static StubBackend backend(String name) {
        return BACKENDS.get(name);
    }

    static String riderToken() {
        return TestTokens.valid(RIDER_ID, "RIDER");
    }

    HttpResponse<String> get(String pathAndQuery) throws IOException, InterruptedException {
        return send(request(pathAndQuery).GET());
    }

    HttpResponse<String> get(String pathAndQuery, String token) throws IOException, InterruptedException {
        return send(request(pathAndQuery).header("Authorization", "Bearer " + token).GET());
    }

    HttpRequest.Builder request(String pathAndQuery) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery));
    }

    HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
