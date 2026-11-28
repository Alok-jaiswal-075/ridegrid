package io.github.alokjaiswal075.ridegrid.notification;

import io.github.alokjaiswal075.ridegrid.notification.SseClient.Event;
import io.github.alokjaiswal075.ridegrid.notification.app.SseHub;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** The SSE endpoint over a real socket: who receives what, heartbeats, and streams that go away. */
class SseStreamIT extends NotificationIntegrationTest {

    private static final Duration SOON = Duration.ofSeconds(5);

    @LocalServerPort
    int port;

    @Autowired
    SseHub hub;

    @Autowired
    MeterRegistry meters;

    @Test
    void aStreamNeedsAToken() throws Exception {
        assertThat(SseClient.statusWithoutToken(port)).isEqualTo(401);
    }

    @Test
    void aConnectedUserGetsTheirEventsWithTheSourceId() throws Exception {
        UUID rider = UUID.randomUUID();
        try (SseClient stream = SseClient.connect(port, TestTokens.forUser(rider, "RIDER"))) {
            assertThat(stream.next(SOON).comment()).as("the stream says it's open").isEqualTo("connected");

            hub.send(rider, "trip.updated", "event-1", Map.of("status", "DRIVER_ASSIGNED"));

            Event event = stream.nextNamed("trip.updated", SOON);
            assertThat(event).isNotNull();
            assertThat(event.id()).isEqualTo("event-1");
            assertThat(event.data()).isEqualTo("{\"status\":\"DRIVER_ASSIGNED\"}");
        }
    }

    @Test
    void everyOpenStreamOfAUserGetsTheEventAndNobodyElse() throws Exception {
        UUID rider = UUID.randomUUID();
        try (SseClient laptop = SseClient.connect(port, TestTokens.forUser(rider, "RIDER"));
             SseClient phone = SseClient.connect(port, TestTokens.forUser(rider, "RIDER"));
             SseClient stranger = SseClient.connect(port, TestTokens.forUser(UUID.randomUUID(), "RIDER"))) {
            await().atMost(SOON).until(() -> hub.connections() >= 3);

            assertThat(hub.send(rider, "trip.updated", "event-2", Map.of("status", "COMPLETED"))).isEqualTo(2);

            assertThat(laptop.nextNamed("trip.updated", SOON)).isNotNull();
            assertThat(phone.nextNamed("trip.updated", SOON)).isNotNull();
            assertThat(stranger.nextNamed("trip.updated", Duration.ofMillis(800))).isNull();
        }
    }

    @Test
    void aQuietStreamGetsHeartbeats() throws Exception {
        try (SseClient stream = SseClient.connect(port, TestTokens.forUser(UUID.randomUUID(), "DRIVER"))) {
            stream.next(SOON);

            Event beat = stream.next(SOON);

            assertThat(beat).isNotNull();
            assertThat(beat.comment()).isEqualTo("ping");
        }
    }

    @Test
    void aClosedStreamIsForgottenAndNoLongerCounted() throws Exception {
        UUID user = UUID.randomUUID();
        SseClient stream = SseClient.connect(port, TestTokens.forUser(user, "DRIVER"));
        stream.next(SOON);
        int before = hub.connections();
        double gaugeBefore = openStreamsGauge();
        assertThat(gaugeBefore).isPositive();

        stream.close();

        await().atMost(SOON).until(() -> hub.connections() < before && openStreamsGauge() < gaugeBefore);
        assertThat(hub.send(user, "trip.updated", "event-3", Map.of())).isZero();
    }

    private double openStreamsGauge() {
        return meters.get("ridegrid.sse.connections").gauge().value();
    }
}
