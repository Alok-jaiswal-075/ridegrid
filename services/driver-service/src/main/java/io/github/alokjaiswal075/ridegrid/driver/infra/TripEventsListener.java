package io.github.alokjaiswal075.ridegrid.driver.infra;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.driver.app.TripEnds;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/**
 * Frees a driver when their trip ends. No inbox table is needed: end-trip.lua only acts on a driver still tied to
 * that trip, so a redelivered event finds nothing to do.
 */
@Component
public class TripEventsListener {

    static final Set<String> TRIP_ENDED = Set.of(
            EventTypes.TRIP_COMPLETED, EventTypes.TRIP_CANCELLED, EventTypes.TRIP_UNFULFILLED);

    private static final Logger log = LoggerFactory.getLogger(TripEventsListener.class);

    private final EventCodec codec;
    private final TripEnds tripEnds;

    public TripEventsListener(EventCodec codec, TripEnds tripEnds) {
        this.codec = codec;
        this.tripEnds = tripEnds;
    }

    @KafkaListener(topics = Topics.TRIP_EVENTS, groupId = "driver-service")
    public void on(ConsumerRecord<String, String> record) {
        Optional<EventEnvelope<?>> decoded = codec.decode(record.value());
        if (decoded.isEmpty()) {
            log.debug("Skipping an event type this version doesn't know (key {})", record.key());
            return;
        }
        EventEnvelope<?> envelope = decoded.get();
        if (TRIP_ENDED.contains(envelope.eventType()) && envelope.payload() instanceof TripSnapshot trip
                && trip.driverId() != null) {
            tripEnds.tripEnded(trip.driverId(), trip.tripId(), envelope.eventType());
        }
    }
}
