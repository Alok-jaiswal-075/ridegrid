package io.github.alokjaiswal075.ridegrid.dispatch.app;

import io.github.alokjaiswal075.ridegrid.contracts.EventPayload;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.messaging.outbox.OutboxWriter;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Records a {@code dispatch.*} event in the current transaction, keyed by trip id. */
@Component
public class DispatchEvents {

    private final OutboxWriter outbox;

    public DispatchEvents(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    public void record(UUID tripId, String eventType, EventPayload payload) {
        outbox.append(Topics.DISPATCH_EVENTS, tripId.toString(), eventType, payload);
    }
}
