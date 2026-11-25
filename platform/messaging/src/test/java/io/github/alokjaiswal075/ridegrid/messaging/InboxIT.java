package io.github.alokjaiswal075.ridegrid.messaging;

import io.github.alokjaiswal075.ridegrid.contracts.DispatchFailed;
import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.messaging.inbox.InboxHandler;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.StreamSupport;

import static io.github.alokjaiswal075.ridegrid.messaging.KafkaTestRecords.awaitRecord;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * The inbox and the listener error handling: each event takes effect once, a broken record ends up on the DLT,
 * and the partition keeps flowing.
 */
class InboxIT extends MessagingIntegrationTest {

    private static final String DLT = Topics.deadLetter(RecordingListener.TOPIC);

    @Autowired
    InboxHandler inbox;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EventCodec codec;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    RecordingListener listener;

    @BeforeEach
    void cleanInbox() {
        jdbc.sql("DELETE FROM processed_events WHERE consumer <> ?").param(RecordingListener.CONSUMER).update();
    }

    @Test
    void anEventTakesEffectOncePerConsumer() {
        UUID eventId = UUID.randomUUID();
        AtomicInteger effects = new AtomicInteger();

        assertThat(inbox.handleOnce("trip-service", eventId, effects::incrementAndGet)).isTrue();
        assertThat(inbox.handleOnce("trip-service", eventId, effects::incrementAndGet)).isFalse();
        assertThat(inbox.handleOnce("dispatch-service", eventId, effects::incrementAndGet))
                .as("another consumer applies it independently").isTrue();

        assertThat(effects).hasValue(2);
    }

    @Test
    void failedWorkIsNotRememberedSoTheRetryRuns() {
        UUID eventId = UUID.randomUUID();

        assertThatThrownBy(() -> inbox.handleOnce("trip-service", eventId, () -> {
            throw new IllegalStateException("database constraint");
        })).isInstanceOf(IllegalStateException.class);

        AtomicInteger effects = new AtomicInteger();
        assertThat(inbox.handleOnce("trip-service", eventId, effects::incrementAndGet)).isTrue();
        assertThat(effects).hasValue(1);
    }

    @Test
    void concurrentDeliveriesOfOneEventTakeEffectOnce() throws Exception {
        UUID eventId = UUID.randomUUID();
        AtomicInteger effects = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();

        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 16; i++) {
                results.add(threads.submit(() -> {
                    start.await();
                    return inbox.handleOnce("trip-service", eventId, effects::incrementAndGet);
                }));
            }
            start.countDown();
        }

        long applied = 0;
        for (Future<Boolean> result : results) {
            applied += result.get() ? 1 : 0;
        }
        assertThat(applied).isEqualTo(1);
        assertThat(effects).hasValue(1);
    }

    @Test
    void cleanupForgetsOnlyIdsOlderThanTheCutoff() {
        UUID old = UUID.randomUUID();
        UUID recent = UUID.randomUUID();
        inbox.handleOnce("trip-service", old, () -> { });
        inbox.handleOnce("trip-service", recent, () -> { });
        jdbc.sql("UPDATE processed_events SET processed_at = ? WHERE event_id = ?")
                .param(OffsetDateTime.ofInstant(Instant.now().minus(Duration.ofDays(15)), ZoneOffset.UTC))
                .param(old)
                .update();

        int deleted = inbox.deleteProcessedBefore(Instant.now().minus(Duration.ofDays(14)));

        assertThat(deleted).isEqualTo(1);
        assertThat(jdbc.sql("SELECT event_id FROM processed_events WHERE consumer = 'trip-service'")
                .query(UUID.class).list()).containsExactly(recent);
    }

    @Test
    void aRedeliveredRecordTakesEffectOnce() {
        EventEnvelope<DispatchFailed> event = event("MAX_ATTEMPTS");
        String value = codec.encode(event);

        kafka.send(RecordingListener.TOPIC, event.aggregateId(), value);
        kafka.send(RecordingListener.TOPIC, event.aggregateId(), value);

        await().atMost(Duration.ofSeconds(20)).until(() -> listener.attempts(event.eventId()) == 2);
        assertThat(listener.applied).containsOnlyOnce(event.eventId());
    }

    @Test
    void aMalformedRecordGoesStraightToTheDeadLetterTopic() {
        String value = "not json " + UUID.randomUUID();

        kafka.send(RecordingListener.TOPIC, "trip-1", value);

        ConsumerRecord<String, String> dead = awaitRecord(DLT, record -> value.equals(record.value()));
        assertThat(headerValues(dead)).anyMatch(header -> header.contains(MalformedEventException.class.getName()));
        assertThat(listener.deliveries(value)).as("no retries for a record that can never be read").isEqualTo(1);
    }

    @Test
    void aRecordThatKeepsFailingIsRetriedThenDeadLetteredAndThePartitionMovesOn() {
        EventEnvelope<DispatchFailed> broken = event(RecordingListener.BOOM);
        EventEnvelope<DispatchFailed> next = event("MAX_ATTEMPTS");

        kafka.send(RecordingListener.TOPIC, "same-key", codec.encode(broken));
        kafka.send(RecordingListener.TOPIC, "same-key", codec.encode(next));

        ConsumerRecord<String, String> dead = awaitRecord(DLT,
                record -> record.value().contains(broken.eventId().toString()));
        assertThat(dead.key()).isEqualTo("same-key");
        assertThat(listener.attempts(broken.eventId())).as("the first try plus two retries").isEqualTo(3);
        await().atMost(Duration.ofSeconds(20)).until(() -> listener.applied.contains(next.eventId()));
        assertThat(listener.applied).doesNotContain(broken.eventId());
    }

    @Test
    void anUnknownEventTypeIsSkippedWithoutRetries() {
        String unknown = """
                {"eventId":"%s","eventType":"trip.teleported","eventVersion":1,
                 "occurredAt":"2026-11-25T10:00:00Z","aggregateId":"trip-1","payload":{}}
                """.formatted(UUID.randomUUID());
        EventEnvelope<DispatchFailed> after = event("MAX_ATTEMPTS");

        kafka.send(RecordingListener.TOPIC, "trip-1", unknown);
        kafka.send(RecordingListener.TOPIC, "trip-1", codec.encode(after));

        await().atMost(Duration.ofSeconds(20)).until(() -> listener.applied.contains(after.eventId()));
        assertThat(listener.deliveries(unknown)).isEqualTo(1);
    }

    private static EventEnvelope<DispatchFailed> event(String reason) {
        UUID tripId = UUID.randomUUID();
        return EventEnvelope.create(EventTypes.DISPATCH_FAILED, tripId.toString(),
                new DispatchFailed(tripId, UUID.randomUUID(), reason), Instant.now());
    }

    private static List<String> headerValues(ConsumerRecord<String, String> record) {
        return StreamSupport.stream(record.headers().spliterator(), false)
                .map(Header::value)
                .map(bytes -> new String(bytes, StandardCharsets.UTF_8))
                .toList();
    }
}
