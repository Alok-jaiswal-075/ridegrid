package io.github.alokjaiswal075.ridegrid.dispatch;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverClient.Candidate;
import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverClient.HoldOutcome;
import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverServiceException;
import io.github.alokjaiswal075.ridegrid.dispatch.config.DriverClientProperties;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.HttpDriverClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The HTTP client against a stub driver-service on a real socket: paths, headers, status mapping, timeouts. */
class HttpDriverClientTest {

    private static final UUID DRIVER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID OFFER = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final UUID TRIP = UUID.fromString("66666666-6666-4666-8666-666666666666");

    /** Canned answers per "METHOD path", used in order; the last one repeats. */
    private final Map<String, Deque<Answer>> answers = new ConcurrentHashMap<>();
    private final Map<String, HttpExchange> lastSeen = new ConcurrentHashMap<>();
    private final Map<String, String> lastQuery = new ConcurrentHashMap<>();
    private HttpServer server;
    private HttpDriverClient client;

    record Answer(int status, String body, long delayMillis) {
    }

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String key = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
            lastSeen.put(key, exchange);
            if (exchange.getRequestURI().getQuery() != null) {
                lastQuery.put(key, exchange.getRequestURI().getQuery());
            }
            Deque<Answer> queue = answers.getOrDefault(key, new ArrayDeque<>(List.of(new Answer(404, "", 0))));
            Answer answer = queue.size() > 1 ? queue.pollFirst() : queue.peekFirst();
            try {
                Thread.sleep(answer.delayMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = answer.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(answer.status(), bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        client = new HttpDriverClient(RestClient.builder(), new DriverClientProperties(
                "http://localhost:" + server.getAddress().getPort(), Duration.ofSeconds(1), Duration.ofMillis(500)),
                "secret-token");
    }

    @AfterEach
    void stopStub() {
        server.stop(0);
        MDC.clear();
    }

    @Test
    void nearbySendsTheSearchAndTheInternalToken() {
        answer("GET /internal/drivers/nearby", 200, """
                [{"driverId": "%s", "lat": 12.98, "lng": 77.60, "distanceMeters": 640}]
                """.formatted(DRIVER));
        MDC.put("requestId", "req-77");

        List<Candidate> found = client.nearby(new GeoPoint(12.97, 77.59), 3, 10);

        assertThat(found).containsExactly(new Candidate(DRIVER, new GeoPoint(12.98, 77.60), 640));
        HttpExchange seen = lastSeen.get("GET /internal/drivers/nearby");
        assertThat(seen.getRequestHeaders().getFirst("X-Internal-Token")).isEqualTo("secret-token");
        assertThat(seen.getRequestHeaders().getFirst("X-Request-Id")).isEqualTo("req-77");
        assertThat(lastQuery.get("GET /internal/drivers/nearby"))
                .contains("lat=12.97", "lng=77.59", "radiusKm=3.0", "limit=10");
    }

    @Test
    void aHoldIsHeldOrRefusedWithTheReason() {
        String path = "POST /internal/drivers/" + DRIVER + "/holds";
        answer(path, 200, "{\"held\": true}");
        assertThat(client.hold(DRIVER, OFFER, TRIP, Duration.ofSeconds(20))).isEqualTo(HoldOutcome.HELD);

        answer(path, 409, "{\"held\": false, \"reason\": \"STALE\"}");
        assertThat(client.hold(DRIVER, OFFER, TRIP, Duration.ofSeconds(20))).isEqualTo(HoldOutcome.STALE);
    }

    @Test
    void aConfirmThatLostItsHoldIsFalse() {
        String path = "POST /internal/drivers/" + DRIVER + "/holds/" + OFFER + "/confirm";
        answer(path, 200, "");
        assertThat(client.confirm(DRIVER, OFFER, TRIP)).isTrue();

        answer(path, 409, "{\"code\": \"HOLD_LOST\"}");
        assertThat(client.confirm(DRIVER, OFFER, TRIP)).isFalse();
    }

    @Test
    void releaseAndDetails() {
        answer("DELETE /internal/drivers/" + DRIVER + "/holds/" + OFFER, 204, "");
        answer("GET /internal/drivers/" + DRIVER, 200, """
                {"driverId": "%s", "displayName": "Ravi", "vehicle": {"summary": "White Maruti Dzire · KA01AB1234"}}
                """.formatted(DRIVER));

        client.release(DRIVER, OFFER);
        var details = client.details(DRIVER);

        assertThat(details.displayName()).isEqualTo("Ravi");
        assertThat(details.vehicleSummary()).isEqualTo("White Maruti Dzire · KA01AB1234");
    }

    @Test
    void aSlowDriverServiceTimesOutQuickly() {
        String path = "POST /internal/drivers/" + DRIVER + "/holds";
        answers.put(path, new ArrayDeque<>(List.of(new Answer(200, "{\"held\": true}", 3_000))));

        long start = System.nanoTime();
        assertThatThrownBy(() -> client.hold(DRIVER, OFFER, TRIP, Duration.ofSeconds(20)))
                .isInstanceOf(DriverServiceException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    void aFailedReadIsRetriedOnceButACommandIsNot() {
        answers.put("GET /internal/drivers/nearby", new ArrayDeque<>(List.of(
                new Answer(503, "", 0), new Answer(200, "[]", 0))));
        assertThat(client.nearby(new GeoPoint(12.97, 77.59), 3, 10)).isEmpty();

        answers.put("POST /internal/drivers/" + DRIVER + "/holds", new ArrayDeque<>(List.of(
                new Answer(503, "", 0), new Answer(200, "{\"held\": true}", 0))));
        assertThatThrownBy(() -> client.hold(DRIVER, OFFER, TRIP, Duration.ofSeconds(20)))
                .isInstanceOf(DriverServiceException.class);
    }

    @Test
    void anUnreachableDriverServiceIsOneKindOfFailure() {
        server.stop(0);

        assertThatThrownBy(() -> client.nearby(new GeoPoint(12.97, 77.59), 3, 10))
                .isInstanceOf(DriverServiceException.class);
    }

    private void answer(String key, int status, String body) {
        answers.put(key, new ArrayDeque<>(List.of(new Answer(status, body, 0))));
    }
}
