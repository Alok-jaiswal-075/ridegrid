package io.github.alokjaiswal075.ridegrid.messaging.outbox;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventPayload;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Records an event in the outbox table as part of the caller's transaction.
 *
 * <p>This is the whole point of the outbox: the state change and the event commit together or not at all.
 * Saving the trip and then sending to Kafka could lose the event if the process died in between; sending first
 * could announce a trip that never committed. Here Kafka is only touched later, by {@link OutboxPublisher}.
 */
public class OutboxWriter {

    private final JdbcClient jdbc;
    private final EventCodec codec;
    private final Clock clock;

    public OutboxWriter(JdbcClient jdbc, EventCodec codec, Clock clock) {
        this.jdbc = jdbc;
        this.codec = codec;
        this.clock = clock;
    }

    /**
     * Appends one event. Behaves like {@code Propagation.MANDATORY}: called without an active transaction it
     * throws, because an event written in its own transaction would no longer be tied to the state change.
     *
     * @param aggregateId the Kafka key; the tripId for every RideGrid event
     * @return the new event's id
     */
    public UUID append(String topic, String aggregateId, String eventType, EventPayload payload) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalTransactionStateException(
                    "OutboxWriter.append must run inside the transaction that makes the state change");
        }
        // Postgres keeps microseconds, so the envelope carries the same instant the row does.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        EventEnvelope<EventPayload> envelope = EventEnvelope.create(eventType, aggregateId, payload, now);
        jdbc.sql("""
                        INSERT INTO outbox_events (id, aggregate_id, topic, event_type, payload, created_at)
                        VALUES (:id, :aggregateId, :topic, :eventType, CAST(:payload AS jsonb), :createdAt)
                        """)
                .param("id", envelope.eventId())
                .param("aggregateId", aggregateId)
                .param("topic", topic)
                .param("eventType", eventType)
                .param("payload", codec.encode(envelope))
                .param("createdAt", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
                .update();
        return envelope.eventId();
    }
}
