package io.github.alokjaiswal075.ridegrid.messaging.outbox;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventPayload;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Records an event in the outbox table as part of the caller's transaction.
 *
 * <p>This is the whole point of the outbox: the state change and the event commit together or not at all.
 * Saving the trip and then sending to Kafka could lose the event if the process died in between; sending first
 * could announce a trip that never committed. Here Kafka is only touched later, by {@link OutboxPublisher}.
 *
 * <p>The row also keeps the trace the caller is part of (a W3C {@code traceparent}), so the event, sent later from
 * another thread, still belongs to the request that caused it.
 */
public class OutboxWriter {

    private final JdbcClient jdbc;
    private final EventCodec codec;
    private final Clock clock;
    private final Tracer tracer;
    private final Propagator propagator;

    public OutboxWriter(JdbcClient jdbc, EventCodec codec, Clock clock, Tracer tracer, Propagator propagator) {
        this.jdbc = jdbc;
        this.codec = codec;
        this.clock = clock;
        this.tracer = tracer;
        this.propagator = propagator;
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
                        INSERT INTO outbox_events (id, aggregate_id, topic, event_type, payload, traceparent, created_at)
                        VALUES (:id, :aggregateId, :topic, :eventType, CAST(:payload AS jsonb), :traceparent,
                                :createdAt)
                        """)
                .param("id", envelope.eventId())
                .param("aggregateId", aggregateId)
                .param("topic", topic)
                .param("eventType", eventType)
                .param("payload", codec.encode(envelope))
                .param("traceparent", currentTraceparent())
                .param("createdAt", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
                .update();
        return envelope.eventId();
    }

    /** The current trace as a {@code traceparent} value, or null when the caller isn't traced. */
    private String currentTraceparent() {
        TraceContext context = tracer.currentTraceContext().context();
        if (context == null) {
            return null;
        }
        Map<String, String> headers = new HashMap<>();
        propagator.inject(context, headers, Map::put);
        return headers.get(OutboxPublisher.TRACEPARENT_HEADER);
    }
}
