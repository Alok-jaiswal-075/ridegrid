package io.github.alokjaiswal075.ridegrid.messaging.outbox;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sends outbox rows to Kafka, oldest first, from one background thread.
 *
 * <p>Each round is one database transaction:
 * <ol>
 *   <li>Take {@code pg_try_advisory_xact_lock}. If another instance of the service holds it, that instance is the
 *   active publisher, and this one skips the round. One publisher at a time is what keeps a trip's events in
 *   order across several instances.</li>
 *   <li>Read up to {@code batchSize} unpublished rows by {@code position}.</li>
 *   <li>Send each one and wait for Kafka's acknowledgement before the next. On the first failure, record it and stop,
 *   because sending the later rows would put them ahead of the failed one.</li>
 * </ol>
 *
 * <p>Delivery is at-least-once: if the process dies after a send but before the commit, the row is sent again on the
 * next round. Consumers drop the duplicate by eventId (the inbox).
 *
 * <p>Each send runs in a span that continues the trace saved with the row. The {@code KafkaTemplate}'s own
 * observation then records the send as a child span and writes it to the record's {@code traceparent} header, so a
 * consumer's work joins the trace of the request that wrote the event.
 */
public class OutboxPublisher implements SmartLifecycle {

    public static final String EVENT_TYPE_HEADER = "event-type";
    public static final String TRACEPARENT_HEADER = "traceparent";

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final int MAX_ERROR_LENGTH = 500;

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final KafkaTemplate<String, String> kafka;
    private final OutboxProperties properties;
    private final Clock clock;
    private final long lockKey;
    private final Tracer tracer;
    private final Propagator propagator;
    private final Counter published;
    private final Counter failures;
    private final AtomicLong lagMillis = new AtomicLong();

    private ScheduledExecutorService executor;
    private volatile boolean running;

    /** One unpublished row, as the publisher reads it. */
    record PendingEvent(UUID id, String aggregateId, String topic, String eventType, String payload,
                        String traceparent) {
    }

    /**
     * @param lockKey the advisory lock id; any number all instances of one service agree on
     */
    public OutboxPublisher(JdbcClient jdbc, TransactionTemplate transactions, KafkaTemplate<String, String> kafka,
                           OutboxProperties properties, Clock clock, long lockKey, MeterRegistry meters,
                           Tracer tracer, Propagator propagator) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.kafka = kafka;
        this.properties = properties;
        this.clock = clock;
        this.lockKey = lockKey;
        this.tracer = tracer;
        this.propagator = propagator;
        this.published = Counter.builder("ridegrid.outbox.published")
                .description("Outbox events sent to Kafka")
                .register(meters);
        this.failures = Counter.builder("ridegrid.outbox.failures")
                .description("Outbox sends that failed and will be retried")
                .register(meters);
        Gauge.builder("ridegrid.outbox.lag", lagMillis, millis -> millis.get() / 1000.0)
                .description("Age of the oldest unpublished outbox event, as seen by the active publisher")
                .baseUnit("seconds")
                .register(meters);
    }

    /**
     * Runs one round.
     *
     * @return how many events were sent; 0 when the outbox is empty, the first send failed, or another instance
     *         holds the lock
     */
    public int publishBatch() {
        Integer sent = transactions.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(?)")
                    .param(lockKey)
                    .query(Boolean.class)
                    .single());
            if (!locked) {
                return 0;
            }
            List<PendingEvent> batch = jdbc.sql("""
                            SELECT id, aggregate_id, topic, event_type, payload::text AS payload, traceparent
                            FROM outbox_events
                            WHERE published_at IS NULL
                            ORDER BY position
                            LIMIT ?
                            """)
                    .param(properties.batchSize())
                    .query(PendingEvent.class)
                    .list();
            int count = 0;
            for (PendingEvent event : batch) {
                Optional<Exception> failure = send(event);
                if (failure.isPresent()) {
                    recordFailure(event, failure.get());
                    break;
                }
                markPublished(event);
                count++;
            }
            refreshLag();
            return count;
        });
        return sent == null ? 0 : sent;
    }

    /**
     * Deletes rows published longer ago than the retention period.
     *
     * @return how many rows were deleted
     */
    public int deletePublishedBefore(Instant cutoff) {
        return jdbc.sql("DELETE FROM outbox_events WHERE published_at < ?")
                .param(utc(cutoff))
                .update();
    }

    public long lockKey() {
        return lockKey;
    }

    private Optional<Exception> send(PendingEvent event) {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(event.topic(), null, event.aggregateId(), event.payload());
        record.headers().add(EVENT_TYPE_HEADER, event.eventType().getBytes(StandardCharsets.UTF_8));
        Span span = publishSpan(event);
        try (Tracer.SpanInScope scope = tracer.withSpan(span)) {
            kafka.send(record).get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return failed(span, e);
        } catch (ExecutionException e) {
            return failed(span, e.getCause() instanceof Exception cause ? cause : e);
        } catch (TimeoutException | RuntimeException e) {
            return failed(span, e);
        } finally {
            span.end();
        }
    }

    /**
     * A span in the trace of the work that wrote the event, or the start of a new trace for an event written outside
     * one. The trace header isn't added to the record here: the template's observation adds it, pointing at its own
     * send span, and a second copy would leave consumers to guess which one counts.
     */
    private Span publishSpan(PendingEvent event) {
        Span.Builder builder = event.traceparent() == null
                ? tracer.spanBuilder().setNoParent()
                : propagator.extract(Map.of(TRACEPARENT_HEADER, event.traceparent()), Map::get);
        return builder.name("outbox publish")
                .tag("ridegrid.event.type", event.eventType())
                .start();
    }

    private static Optional<Exception> failed(Span span, Exception error) {
        span.error(error);
        return Optional.of(error);
    }

    private void markPublished(PendingEvent event) {
        jdbc.sql("UPDATE outbox_events SET published_at = ?, attempts = attempts + 1 WHERE id = ?")
                .param(utc(clock.instant()))
                .param(event.id())
                .update();
        published.increment();
    }

    private void recordFailure(PendingEvent event, Exception error) {
        String message = error.getClass().getSimpleName() + ": " + error.getMessage();
        if (message.length() > MAX_ERROR_LENGTH) {
            message = message.substring(0, MAX_ERROR_LENGTH);
        }
        jdbc.sql("UPDATE outbox_events SET attempts = attempts + 1, last_error = ? WHERE id = ?")
                .param(message)
                .param(event.id())
                .update();
        failures.increment();
        log.warn("Could not publish outbox event {} ({} to {}), will retry: {}",
                event.id(), event.eventType(), event.topic(), message);
    }

    private void refreshLag() {
        Optional<OffsetDateTime> oldest = jdbc.sql("""
                        SELECT created_at FROM outbox_events
                        WHERE published_at IS NULL
                        ORDER BY position
                        LIMIT 1
                        """)
                .query(OffsetDateTime.class)
                .optional();
        lagMillis.set(oldest
                .map(createdAt -> Math.max(0, Duration.between(createdAt.toInstant(), clock.instant()).toMillis()))
                .orElse(0L));
    }

    /** Drains the outbox: keeps going while rounds come back full, then waits for the next tick. */
    private void publishPending() {
        try {
            while (running && publishBatch() == properties.batchSize()) {
                // A full batch means there may be more waiting.
            }
        } catch (RuntimeException e) {
            // Never let an exception escape: the executor would silently cancel all future rounds.
            log.error("Outbox publishing round failed, retrying on the next tick", e);
        }
    }

    private void cleanUp() {
        try {
            int deleted = deletePublishedBefore(clock.instant().minus(properties.retention()));
            if (deleted > 0) {
                log.info("Deleted {} outbox events published more than {} ago", deleted, properties.retention());
            }
        } catch (RuntimeException e) {
            log.error("Outbox cleanup failed, retrying on the next tick", e);
        }
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    @Override
    public void start() {
        executor = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("outbox-publisher").daemon().factory());
        running = true;
        long poll = properties.pollInterval().toMillis();
        long cleanup = properties.cleanupInterval().toMillis();
        executor.scheduleWithFixedDelay(this::publishPending, poll, poll, TimeUnit.MILLISECONDS);
        executor.scheduleWithFixedDelay(this::cleanUp, cleanup, cleanup, TimeUnit.MILLISECONDS);
        log.info("Outbox publisher started (every {} ms, batches of {})", poll, properties.batchSize());
    }

    @Override
    public void stop() {
        running = false;
        if (executor == null) {
            return;
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(properties.sendTimeout().toMillis() + 1000, TimeUnit.MILLISECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public boolean isAutoStartup() {
        return properties.publishEnabled();
    }
}
