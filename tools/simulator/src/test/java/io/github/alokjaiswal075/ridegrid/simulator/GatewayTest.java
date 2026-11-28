package io.github.alokjaiswal075.ridegrid.simulator;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** The simulator's client against a local HTTP server standing in for the gateway. */
class GatewayTest {

    private HttpServer server;
    private Gateway gateway;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> lastIdempotencyKey = new AtomicReference<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/api/auth/token", exchange -> {
            // Rate-limited twice, then let through, as the gateway's login limit does
            int status = calls.incrementAndGet() <= 2 ? 429 : 200;
            byte[] body = status == 200 ? "{\"accessToken\":\"t-1\"}".getBytes(StandardCharsets.UTF_8) : new byte[0];
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/api/trips", exchange -> {
            lastIdempotencyKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            byte[] body = "{\"status\":409,\"code\":\"ACTIVE_TRIP_EXISTS\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/problem+json");
            exchange.sendResponseHeaders(409, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        gateway = new Gateway(URI.create("http://localhost:" + server.getAddress().getPort()), JsonMapper.shared());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void aRateLimitedRequestIsSentAgainUntilItIsLetThrough() throws Exception {
        Gateway.Reply reply = gateway.post("/api/auth/token", null, Map.of("email", "a@sim.test"));

        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.body().path("accessToken").asString()).isEqualTo("t-1");
        assertThat(calls).hasValue(3);
        assertThat(gateway.rateLimited()).isEqualTo(2);
    }

    @Test
    void anErrorKeepsItsProblemCodeAndExtraHeadersAreSent() throws Exception {
        Gateway.Reply reply = gateway.post("/api/trips", "token", Map.of("quoteId", "q-1"),
                Map.of("Idempotency-Key", "sim-1"));

        assertThat(reply.ok()).isFalse();
        assertThat(reply.code()).isEqualTo("ACTIVE_TRIP_EXISTS");
        assertThat(lastIdempotencyKey).hasValue("sim-1");
    }
}
