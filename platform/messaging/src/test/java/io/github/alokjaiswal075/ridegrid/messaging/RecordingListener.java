package io.github.alokjaiswal075.ridegrid.messaging;

import io.github.alokjaiswal075.ridegrid.contracts.DispatchFailed;
import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.messaging.inbox.InboxHandler;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A consumer written the way services write theirs: decode, skip unknown types, apply through the inbox.
 * It records what it saw so tests can count deliveries and effects. A DispatchFailed with reason BOOM always throws,
 * standing in for a downstream that stays broken.
 */
@Component
class RecordingListener {

    static final String TOPIC = "test.inbox.events";
    static final String CONSUMER = "inbox-test";
    static final String BOOM = "BOOM";

    private final EventCodec codec;
    private final InboxHandler inbox;

    final Map<String, AtomicInteger> deliveriesByValue = new ConcurrentHashMap<>();
    final Map<UUID, AtomicInteger> attemptsByEvent = new ConcurrentHashMap<>();
    final List<UUID> applied = new CopyOnWriteArrayList<>();

    RecordingListener(EventCodec codec, InboxHandler inbox) {
        this.codec = codec;
        this.inbox = inbox;
    }

    @KafkaListener(topics = TOPIC, groupId = CONSUMER)
    void on(ConsumerRecord<String, String> record) {
        deliveriesByValue.computeIfAbsent(record.value(), value -> new AtomicInteger()).incrementAndGet();
        Optional<EventEnvelope<?>> decoded = codec.decode(record.value());
        if (decoded.isEmpty()) {
            return;
        }
        EventEnvelope<?> envelope = decoded.get();
        attemptsByEvent.computeIfAbsent(envelope.eventId(), id -> new AtomicInteger()).incrementAndGet();
        inbox.handleOnce(CONSUMER, envelope.eventId(), () -> {
            if (envelope.payload() instanceof DispatchFailed failed && BOOM.equals(failed.reason())) {
                throw new IllegalStateException("Downstream is unavailable");
            }
            applied.add(envelope.eventId());
        });
    }

    int deliveries(String value) {
        AtomicInteger count = deliveriesByValue.get(value);
        return count == null ? 0 : count.get();
    }

    int attempts(UUID eventId) {
        AtomicInteger count = attemptsByEvent.get(eventId);
        return count == null ? 0 : count.get();
    }
}
