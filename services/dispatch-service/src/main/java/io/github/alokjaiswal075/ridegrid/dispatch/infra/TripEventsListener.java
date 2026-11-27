package io.github.alokjaiswal075.ridegrid.dispatch.infra;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.dispatch.app.DispatchJobs;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Reacts to trips being requested (and, later, cancelled). Other trip events are not dispatch's business. */
@Component
public class TripEventsListener {

    private final EventCodec codec;
    private final DispatchJobs jobs;

    public TripEventsListener(EventCodec codec, DispatchJobs jobs) {
        this.codec = codec;
        this.jobs = jobs;
    }

    @KafkaListener(topics = Topics.TRIP_EVENTS, groupId = "dispatch-service")
    @SuppressWarnings("unchecked")
    public void on(ConsumerRecord<String, String> record) {
        Optional<EventEnvelope<?>> decoded = codec.decode(record.value());
        if (decoded.isEmpty()) {
            return;
        }
        EventEnvelope<?> envelope = decoded.get();
        if (EventTypes.TRIP_REQUESTED.equals(envelope.eventType())) {
            jobs.start((EventEnvelope<TripSnapshot>) envelope);
        }
    }
}
