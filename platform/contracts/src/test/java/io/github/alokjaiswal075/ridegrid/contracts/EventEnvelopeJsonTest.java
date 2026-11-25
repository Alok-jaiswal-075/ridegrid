package io.github.alokjaiswal075.ridegrid.contracts;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins the wire format: what producers write is what consumers read, field for field.
 */
class EventEnvelopeJsonTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final UUID TRIP_ID = UUID.fromString("0b6d2c34-5f1e-4c2a-9d3b-7a8e1f2c3d4e");
    private static final UUID RIDER_ID = UUID.fromString("1c7e3d45-6a2f-4d3b-8e4c-8b9f2a3d4e5f");
    private static final UUID DRIVER_ID = UUID.fromString("2d8f4e56-7b3a-4e4c-9f5d-9cab3b4e5f60");
    private static final UUID OFFER_ID = UUID.fromString("3e905f67-8c4b-4f5d-8a6e-adbc4c5f6071");
    private static final Instant NOW = Instant.parse("2026-11-25T10:00:00.123Z");

    private static final GeoPoint PICKUP = new GeoPoint(12.9716, 77.5946);
    private static final GeoPoint DROPOFF = new GeoPoint(12.9352, 77.6245);
    private static final DriverInfo DRIVER = new DriverInfo("Ravi", "White Maruti Dzire · KA01AB1234");

    @Test
    void writesTheDocumentedEnvelopeShape() {
        var envelope = EventEnvelope.create(EventTypes.TRIP_REQUESTED, TRIP_ID.toString(), requestedTrip(), NOW);

        JsonNode json = MAPPER.readTree(MAPPER.writeValueAsString(envelope));

        assertThat(json.get("eventId").asString()).isEqualTo(envelope.eventId().toString());
        assertThat(json.get("eventType").asString()).isEqualTo("trip.requested");
        assertThat(json.get("eventVersion").asInt()).isEqualTo(1);
        assertThat(json.get("occurredAt").asString()).isEqualTo("2026-11-25T10:00:00.123Z");
        assertThat(json.get("aggregateId").asString()).isEqualTo(TRIP_ID.toString());

        JsonNode payload = json.get("payload");
        assertThat(payload.get("fare").get("amount").asLong()).isEqualTo(18_500);
        assertThat(payload.get("fare").get("currency").asString()).isEqualTo("INR");
        assertThat(payload.get("pickup").get("lat").asDouble()).isEqualTo(12.9716);
        assertThat(payload.has("driverId")).as("null fields are left out").isFalse();
        assertThat(payload.has("driver")).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("oneEnvelopePerType")
    void everyEventTypeSurvivesARoundTrip(String eventType, EventEnvelope<?> original) {
        String json = MAPPER.writeValueAsString(original);

        EventEnvelope<?> read = decode(json);

        assertThat(read).isEqualTo(original);
        assertThat(read.payload()).isInstanceOf(EventTypes.payloadType(eventType).orElseThrow());
    }

    @Test
    void everyKnownTypeIsCoveredByTheRoundTrip() {
        assertThat(oneEnvelopePerType().stream().map(args -> (String) args.get()[0]))
                .containsExactlyInAnyOrderElementsOf(EventTypes.all());
    }

    @Test
    void ignoresFieldsAddedByANewerProducer() {
        String json = """
                {"eventId":"%s","eventType":"dispatch.failed","eventVersion":1,
                 "occurredAt":"2026-11-25T10:00:00Z","aggregateId":"%s","traceId":"abc",
                 "payload":{"tripId":"%s","riderId":"%s","reason":"MAX_ATTEMPTS","attempts":5}}
                """.formatted(UUID.randomUUID(), TRIP_ID, TRIP_ID, RIDER_ID);

        EventEnvelope<?> read = decode(json);

        assertThat(read.payload()).isEqualTo(new DispatchFailed(TRIP_ID, RIDER_ID, "MAX_ATTEMPTS"));
    }

    @Test
    void unknownEventTypesHaveNoPayloadType() {
        assertThat(EventTypes.payloadType("trip.teleported")).isEmpty();
    }

    @Test
    void refusesAPayloadThatDoesNotMatchTheEventType() {
        var failed = new DispatchFailed(TRIP_ID, RIDER_ID, "MAX_ATTEMPTS");

        assertThatThrownBy(() -> EventEnvelope.create(EventTypes.TRIP_REQUESTED, TRIP_ID.toString(), failed, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("TripSnapshot");
    }

    /** The two-step read every consumer does: the type first, then the envelope with the matching payload class. */
    private static EventEnvelope<?> decode(String json) {
        String eventType = MAPPER.readTree(json).get("eventType").asString();
        Class<? extends EventPayload> payloadClass = EventTypes.payloadType(eventType).orElseThrow();
        JavaType type = MAPPER.getTypeFactory().constructParametricType(EventEnvelope.class, payloadClass);
        return MAPPER.readValue(json, type);
    }

    private static TripSnapshot requestedTrip() {
        return new TripSnapshot(TRIP_ID, RIDER_ID, null, "REQUESTED", PICKUP, DROPOFF, Money.inr(18_500),
                new BigDecimal("1.00"), null, null, null);
    }

    private static TripSnapshot tripWithDriver(String status) {
        return new TripSnapshot(TRIP_ID, RIDER_ID, DRIVER_ID, status, PICKUP, DROPOFF, Money.inr(18_500),
                new BigDecimal("1.25"), DRIVER, null, null);
    }

    private static List<Arguments> oneEnvelopePerType() {
        var cancelled = new TripSnapshot(TRIP_ID, RIDER_ID, DRIVER_ID, "CANCELLED", PICKUP, DROPOFF,
                Money.inr(18_500), new BigDecimal("1.00"), DRIVER, "RIDER", "Changed plans");
        var unfulfilled = new TripSnapshot(TRIP_ID, RIDER_ID, null, "UNFULFILLED", PICKUP, DROPOFF,
                Money.inr(18_500), new BigDecimal("1.00"), null, null, null);
        var offer = new OfferCreated(OFFER_ID, TRIP_ID, DRIVER_ID, RIDER_ID, PICKUP, DROPOFF, Money.inr(18_500), 1_250,
                NOW.plusSeconds(15));

        return List.of(
                args(EventTypes.TRIP_REQUESTED, requestedTrip()),
                args(EventTypes.TRIP_DRIVER_ASSIGNED, tripWithDriver("DRIVER_ASSIGNED")),
                args(EventTypes.TRIP_DRIVER_ARRIVED, tripWithDriver("DRIVER_ARRIVED")),
                args(EventTypes.TRIP_STARTED, tripWithDriver("IN_PROGRESS")),
                args(EventTypes.TRIP_COMPLETED, tripWithDriver("COMPLETED")),
                args(EventTypes.TRIP_CANCELLED, cancelled),
                args(EventTypes.TRIP_UNFULFILLED, unfulfilled),
                args(EventTypes.DISPATCH_OFFER_CREATED, offer),
                args(EventTypes.DISPATCH_OFFER_EXPIRED, new OfferClosed(OFFER_ID, TRIP_ID, DRIVER_ID, "EXPIRED")),
                args(EventTypes.DISPATCH_OFFER_CANCELLED,
                        new OfferClosed(OFFER_ID, TRIP_ID, DRIVER_ID, "TRIP_CANCELLED")),
                args(EventTypes.DISPATCH_DRIVER_ASSIGNED,
                        new DriverAssigned(TRIP_ID, RIDER_ID, OFFER_ID, DRIVER_ID, DRIVER)),
                args(EventTypes.DISPATCH_FAILED, new DispatchFailed(TRIP_ID, RIDER_ID, "MAX_SEARCH_TIME")));
    }

    private static Arguments args(String eventType, EventPayload payload) {
        return Arguments.of(eventType, EventEnvelope.create(eventType, TRIP_ID.toString(), payload, NOW));
    }
}
