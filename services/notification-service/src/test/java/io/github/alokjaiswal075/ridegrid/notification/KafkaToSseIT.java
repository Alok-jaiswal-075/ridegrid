package io.github.alokjaiswal075.ridegrid.notification;

import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.contracts.OfferCreated;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import io.github.alokjaiswal075.ridegrid.notification.SseClient.Event;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** A Kafka record reaches the right user's open stream. */
class KafkaToSseIT extends NotificationIntegrationTest {

    private static final Duration SOON = Duration.ofSeconds(15);

    @LocalServerPort
    int port;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    EventCodec codec;

    @Autowired
    KafkaListenerEndpointRegistry listeners;

    /** The listener starts at the latest offset, so it must own its partitions before anything is sent. */
    @BeforeEach
    void listenerIsAssigned() {
        MessageListenerContainer fanOut = listeners.getListenerContainer("notification-fan-out");
        await().atMost(Duration.ofSeconds(30)).until(() ->
                fanOut.getAssignedPartitions() != null && fanOut.getAssignedPartitions().size() == 6);
    }

    @Test
    void aTripEventReachesTheRidersStream() throws Exception {
        UUID rider = UUID.randomUUID();
        UUID driver = UUID.randomUUID();
        UUID tripId = UUID.randomUUID();
        try (SseClient stream = SseClient.connect(port, TestTokens.forUser(rider, "RIDER"))) {
            var event = EventEnvelope.create(EventTypes.TRIP_DRIVER_ASSIGNED, tripId.toString(),
                    new TripSnapshot(tripId, rider, driver, "DRIVER_ASSIGNED", new GeoPoint(12.9756, 77.6050),
                            new GeoPoint(12.9352, 77.6245), Money.inr(14_100), new BigDecimal("1.00"),
                            new DriverInfo("Ravi", "White Maruti Dzire · KA01AB1234"), null, null),
                    Instant.now());

            kafka.send(Topics.TRIP_EVENTS, tripId.toString(), codec.encode(event));

            Event received = stream.nextNamed("trip.updated", SOON);
            assertThat(received).as("trip.updated within %s", SOON).isNotNull();
            assertThat(received.id()).isEqualTo(event.eventId().toString());
            JsonNode data = JsonMapper.shared().readTree(received.data());
            assertThat(data.get("status").asString()).isEqualTo("DRIVER_ASSIGNED");
            assertThat(data.get("event").asString()).isEqualTo("trip.driver-assigned");
            assertThat(data.get("driver").get("name").asString()).isEqualTo("Ravi");
        }
    }

    @Test
    void anOfferReachesTheDriversStream() throws Exception {
        UUID driver = UUID.randomUUID();
        UUID tripId = UUID.randomUUID();
        try (SseClient stream = SseClient.connect(port, TestTokens.forUser(driver, "DRIVER"))) {
            var event = EventEnvelope.create(EventTypes.DISPATCH_OFFER_CREATED, tripId.toString(),
                    new OfferCreated(UUID.randomUUID(), tripId, driver, UUID.randomUUID(),
                            new GeoPoint(12.9756, 77.6050), new GeoPoint(12.9352, 77.6245), Money.inr(14_100), 640,
                            Instant.now().plusSeconds(15)), Instant.now());

            kafka.send(Topics.DISPATCH_EVENTS, tripId.toString(), codec.encode(event));

            Event received = stream.nextNamed("offer.created", SOON);
            assertThat(received).isNotNull();
            assertThat(JsonMapper.shared().readTree(received.data()).get("distanceMeters").asInt()).isEqualTo(640);
        }
    }
}
