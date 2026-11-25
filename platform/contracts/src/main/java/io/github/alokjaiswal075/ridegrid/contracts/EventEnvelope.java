package io.github.alokjaiswal075.ridegrid.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The value of every Kafka record, sent as a JSON string. The record key is {@code aggregateId}.
 *
 * <p>A consumer reads {@code eventType} first, looks up the payload class in {@link EventTypes#payloadType}, then reads
 * the whole envelope with that payload type. {@code eventId} is what the inbox uses to drop duplicates.
 *
 * @param eventId      unique per event; the outbox row id on the producer side
 * @param eventType    one of {@link EventTypes}
 * @param eventVersion the payload's schema version
 * @param occurredAt   when the state change committed (UTC)
 * @param aggregateId  the id of the thing that changed: the tripId for every RideGrid event
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventEnvelope<P extends EventPayload>(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        String aggregateId,
        P payload) {

    public EventEnvelope {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(aggregateId, "aggregateId");
        Objects.requireNonNull(payload, "payload");
        if (eventVersion < 1) {
            throw new IllegalArgumentException("eventVersion must be at least 1, was " + eventVersion);
        }
    }

    /**
     * Creates a new event with a fresh id at the current version. It refuses a payload that doesn't belong to the
     * event type, so a producer bug fails at the source instead of in every consumer.
     */
    public static <P extends EventPayload> EventEnvelope<P> create(
            String eventType, String aggregateId, P payload, Instant occurredAt) {
        Class<? extends EventPayload> expected = EventTypes.payloadType(eventType)
                .orElseThrow(() -> new IllegalArgumentException("Unknown event type: " + eventType));
        if (!expected.isInstance(payload)) {
            throw new IllegalArgumentException("Event type " + eventType + " carries " + expected.getSimpleName()
                    + ", not " + payload.getClass().getSimpleName());
        }
        return new EventEnvelope<>(UUID.randomUUID(), eventType, EventTypes.CURRENT_VERSION, occurredAt,
                aggregateId, payload);
    }
}
