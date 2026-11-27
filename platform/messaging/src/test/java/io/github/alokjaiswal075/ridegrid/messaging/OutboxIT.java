package io.github.alokjaiswal075.ridegrid.messaging;

import io.github.alokjaiswal075.ridegrid.contracts.DispatchFailed;
import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.messaging.outbox.OutboxPublisher;
import io.github.alokjaiswal075.ridegrid.messaging.outbox.OutboxWriter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static io.github.alokjaiswal075.ridegrid.messaging.KafkaTestRecords.consume;
import static org.awaitility.Awaitility.await;

/**
 * The outbox against real Postgres and Kafka: what commits is sent, in order, exactly by the lock holder.
 */
class OutboxIT extends MessagingIntegrationTest {

    @Autowired
    OutboxWriter writer;

    @Autowired
    OutboxPublisher publisher;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    DataSource dataSource;

    @Autowired
    EventCodec codec;

    @Autowired
    MeterRegistry meters;

    @Autowired
    Tracer tracer;

    private String topic;

    @BeforeEach
    void cleanOutbox() {
        jdbc.sql("DELETE FROM outbox_events").update();
        topic = "test.outbox." + UUID.randomUUID();
    }

    @Test
    void appendOutsideATransactionIsRefused() {
        assertThatThrownBy(() -> writer.append(topic, "trip-1", EventTypes.DISPATCH_FAILED, failed()))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(unpublishedCount()).isZero();
    }

    @Test
    void committedEventIsSentWithItsKeyTypeHeaderAndEnvelope() {
        UUID tripId = UUID.randomUUID();
        var payload = new DispatchFailed(tripId, UUID.randomUUID(), "MAX_ATTEMPTS");
        double sentBefore = meters.counter("ridegrid.outbox.published").count();

        UUID eventId = transactions.execute(status ->
                writer.append(topic, tripId.toString(), EventTypes.DISPATCH_FAILED, payload));
        int sent = publisher.publishBatch();

        assertThat(sent).isEqualTo(1);
        ConsumerRecord<String, String> record = consume(topic, 1).getFirst();
        assertThat(record.key()).isEqualTo(tripId.toString());
        assertThat(new String(record.headers().lastHeader("event-type").value(), StandardCharsets.UTF_8))
                .isEqualTo(EventTypes.DISPATCH_FAILED);
        EventEnvelope<?> envelope = codec.decode(record.value()).orElseThrow();
        assertThat(envelope.eventId()).isEqualTo(eventId);
        assertThat(envelope.aggregateId()).isEqualTo(tripId.toString());
        assertThat(envelope.payload()).isEqualTo(payload);

        Map<String, Object> row = jdbc.sql("SELECT published_at, attempts FROM outbox_events WHERE id = ?")
                .param(eventId).query().singleRow();
        assertThat(row.get("published_at")).isNotNull();
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat(meters.counter("ridegrid.outbox.published").count()).isEqualTo(sentBefore + 1);
    }

    @Test
    void anEventStaysInTheTraceOfTheWorkThatWroteIt() {
        Span request = tracer.nextSpan().name("request").start();
        UUID eventId;
        try (Tracer.SpanInScope scope = tracer.withSpan(request)) {
            eventId = appendCommitted(topic);
        } finally {
            request.end();
        }
        String traceId = request.context().traceId();
        assertThat(storedTraceparent(eventId)).as("version, trace id, the request's span id, flags")
                .startsWith("00-" + traceId + "-" + request.context().spanId() + "-");

        publisher.publishBatch();

        String sent = onlyTraceparent(consume(topic, 1).getFirst());
        assertThat(sent.substring(3, 35)).as("the request's trace").isEqualTo(traceId);
        assertThat(sent).as("whose parent is the send, not the request itself")
                .doesNotContain(request.context().spanId());
    }

    @Test
    void anEventWrittenOutsideATraceStartsOneWhenSent() {
        UUID eventId = appendCommitted(topic);
        assertThat(storedTraceparent(eventId)).isNull();

        publisher.publishBatch();

        assertThat(onlyTraceparent(consume(topic, 1).getFirst())).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-0[0-3]");
    }

    @Test
    void rolledBackEventIsNeverWritten() {
        transactions.executeWithoutResult(status -> {
            writer.append(topic, "trip-1", EventTypes.DISPATCH_FAILED, failed());
            status.setRollbackOnly();
        });

        assertThat(unpublishedCount()).isZero();
        assertThat(publisher.publishBatch()).isZero();
    }

    @Test
    void eventsAreSentInTheOrderTheyWereWritten() {
        String tripId = UUID.randomUUID().toString();
        List<UUID> written = new ArrayList<>();
        transactions.executeWithoutResult(status -> IntStream.range(0, 5).forEach(i ->
                written.add(writer.append(topic, tripId, EventTypes.DISPATCH_FAILED, failed()))));
        transactions.executeWithoutResult(status ->
                written.add(writer.append(topic, tripId, EventTypes.DISPATCH_FAILED, failed())));

        assertThat(publisher.publishBatch()).isEqualTo(6);

        List<UUID> received = consume(topic, 6).stream()
                .map(record -> codec.decode(record.value()).orElseThrow().eventId())
                .toList();
        assertThat(received).containsExactlyElementsOf(written);
    }

    @Test
    void anotherInstanceHoldingTheLockMakesThisOneSkipTheRound() throws Exception {
        transactions.executeWithoutResult(status ->
                writer.append(topic, "trip-1", EventTypes.DISPATCH_FAILED, failed()));

        try (Connection otherInstance = dataSource.getConnection()) {
            otherInstance.setAutoCommit(false);
            try (PreparedStatement lock = otherInstance.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                lock.setLong(1, publisher.lockKey());
                lock.execute();
            }

            assertThat(publisher.publishBatch()).as("skipped while the other instance publishes").isZero();
            assertThat(unpublishedCount()).isEqualTo(1);

            otherInstance.rollback();
        }

        assertThat(publisher.publishBatch()).isEqualTo(1);
        assertThat(unpublishedCount()).isZero();
    }

    @Test
    void aFailedSendStopsTheBatchSoLaterEventsCannotOvertakeIt() {
        UUID first = appendCommitted(topic);
        UUID broken = appendCommitted("not a valid topic!");
        UUID third = appendCommitted(topic);

        assertThat(publisher.publishBatch()).isEqualTo(1);

        assertThat(publishedAt(first)).isNotNull();
        assertThat(publishedAt(broken)).isNull();
        assertThat(publishedAt(third)).as("held back behind the failed event").isNull();
        Map<String, Object> failedRow = jdbc.sql("SELECT attempts, last_error FROM outbox_events WHERE id = ?")
                .param(broken).query().singleRow();
        assertThat(failedRow.get("attempts")).isEqualTo(1);
        assertThat((String) failedRow.get("last_error")).isNotBlank();

        // Once the cause is fixed, the next round sends the stuck event and then the one behind it.
        jdbc.sql("UPDATE outbox_events SET topic = ? WHERE id = ?").param(topic).param(broken).update();
        assertThat(publisher.publishBatch()).isEqualTo(2);
        assertThat(consume(topic, 3).stream().map(r -> codec.decode(r.value()).orElseThrow().eventId()))
                .containsExactly(first, broken, third);
    }

    @Test
    void cleanupDeletesOnlyEventsPublishedBeforeTheCutoff() {
        UUID old = appendCommitted(topic);
        UUID recent = appendCommitted(topic);
        UUID pending = appendCommitted(topic);
        Instant now = Instant.now();
        setPublishedAt(old, now.minus(Duration.ofDays(8)));
        setPublishedAt(recent, now.minus(Duration.ofDays(1)));

        int deleted = publisher.deletePublishedBefore(now.minus(Duration.ofDays(7)));

        assertThat(deleted).isEqualTo(1);
        List<UUID> remaining = jdbc.sql("SELECT id FROM outbox_events").query(UUID.class).list();
        assertThat(remaining).containsExactlyInAnyOrder(recent, pending);
    }

    @Test
    void backgroundPublisherSendsWithoutBeingAsked() {
        UUID eventId = appendCommitted(topic);
        publisher.start();
        try {
            ConsumerRecord<String, String> record = consume(topic, 1).getFirst();
            assertThat(codec.decode(record.value()).orElseThrow().eventId()).isEqualTo(eventId);
            await().atMost(Duration.ofSeconds(5)).until(() -> publishedAt(eventId) != null);
        } finally {
            publisher.stop();
        }
    }

    private UUID appendCommitted(String targetTopic) {
        return transactions.execute(status ->
                writer.append(targetTopic, "trip-1", EventTypes.DISPATCH_FAILED, failed()));
    }

    private static DispatchFailed failed() {
        return new DispatchFailed(UUID.randomUUID(), UUID.randomUUID(), "MAX_ATTEMPTS");
    }

    private String storedTraceparent(UUID eventId) {
        return jdbc.sql("SELECT traceparent FROM outbox_events WHERE id = ?")
                .param(eventId).query(String.class).optional().orElse(null);
    }

    /** The record's traceparent, checking there is exactly one: a consumer would read only the last. */
    private static String onlyTraceparent(ConsumerRecord<String, String> record) {
        List<Header> headers = new ArrayList<>();
        record.headers().headers(OutboxPublisher.TRACEPARENT_HEADER).forEach(headers::add);
        assertThat(headers).hasSize(1);
        return new String(headers.getFirst().value(), StandardCharsets.UTF_8);
    }

    private int unpublishedCount() {
        return jdbc.sql("SELECT count(*) FROM outbox_events WHERE published_at IS NULL").query(Integer.class).single();
    }

    private OffsetDateTime publishedAt(UUID id) {
        return jdbc.sql("SELECT published_at FROM outbox_events WHERE id = ?")
                .param(id).query(OffsetDateTime.class).optional().orElse(null);
    }

    private void setPublishedAt(UUID id, Instant at) {
        jdbc.sql("UPDATE outbox_events SET published_at = ? WHERE id = ?")
                .param(OffsetDateTime.ofInstant(at, ZoneOffset.UTC)).param(id).update();
    }
}
