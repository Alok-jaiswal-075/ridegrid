package io.github.alokjaiswal075.ridegrid.trip.infra;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import io.github.alokjaiswal075.ridegrid.trip.app.DispatchResults;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Reads dispatch's decisions. A failure is retried, then dead-lettered, by the shared error handler. */
@Component
public class DispatchEventsListener {

    private static final Logger log = LoggerFactory.getLogger(DispatchEventsListener.class);

    private final EventCodec codec;
    private final DispatchResults results;

    public DispatchEventsListener(EventCodec codec, DispatchResults results) {
        this.codec = codec;
        this.results = results;
    }

    @KafkaListener(topics = Topics.DISPATCH_EVENTS, groupId = "trip-service")
    public void on(ConsumerRecord<String, String> record) {
        Optional<EventEnvelope<?>> decoded = codec.decode(record.value());
        if (decoded.isEmpty()) {
            log.debug("Skipping an event type this version doesn't know (key {})", record.key());
            return;
        }
        results.apply(decoded.get());
    }
}
