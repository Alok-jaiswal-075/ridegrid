package io.github.alokjaiswal075.ridegrid.notification.infra;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import io.github.alokjaiswal075.ridegrid.notification.app.NotificationRoutes;
import io.github.alokjaiswal075.ridegrid.notification.app.NotificationRoutes.Delivery;
import io.github.alokjaiswal075.ridegrid.notification.app.SseHub;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Pushes every trip and dispatch event to the users it concerns who are connected to this instance.
 *
 * <p>The consumer group is unique to this instance ({@code notification-<random uuid>}), so every instance receives
 * every event and serves its own connections. It starts at the latest offset: these are live updates, and a client
 * that reconnects reads the current state from the owning service instead of replaying history. No inbox is
 * needed: each SSE event carries the source event id, so a client can drop a repeat.
 */
@Component
public class EventsListener {

    private final EventCodec codec;
    private final SseHub hub;

    public EventsListener(EventCodec codec, SseHub hub) {
        this.codec = codec;
        this.hub = hub;
    }

    @KafkaListener(
            id = "notification-fan-out",
            topics = {Topics.TRIP_EVENTS, Topics.DISPATCH_EVENTS},
            groupId = "notification-#{T(java.util.UUID).randomUUID()}",
            properties = "auto.offset.reset=latest")
    public void on(ConsumerRecord<String, String> record) {
        Optional<EventEnvelope<?>> decoded = codec.decode(record.value());
        if (decoded.isEmpty()) {
            return;
        }
        EventEnvelope<?> envelope = decoded.get();
        for (Delivery delivery : NotificationRoutes.route(envelope)) {
            hub.send(delivery.userId(), delivery.eventName(), envelope.eventId().toString(), delivery.data());
        }
    }
}
