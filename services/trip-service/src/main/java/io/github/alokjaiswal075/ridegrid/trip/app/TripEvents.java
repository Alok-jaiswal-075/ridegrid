package io.github.alokjaiswal075.ridegrid.trip.app;

import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.messaging.outbox.OutboxWriter;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import org.springframework.stereotype.Component;

/**
 * Records a {@code trip.*} event for a change, in the transaction that made it. The outbox publisher sends it to
 * Kafka afterwards, keyed by trip id, so every consumer sees one trip's events in order.
 */
@Component
public class TripEvents {

    private final OutboxWriter outbox;

    public TripEvents(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    /** @param eventType one of the {@code EventTypes.TRIP_*} constants */
    public void record(Trip trip, String eventType) {
        outbox.append(Topics.TRIP_EVENTS, trip.id().toString(), eventType, snapshot(trip));
    }

    /** Every trip event carries the whole trip as it is after the change; consumers pick what they need. */
    static TripSnapshot snapshot(Trip trip) {
        DriverInfo driver = trip.driverName() == null ? null
                : new DriverInfo(trip.driverName(), trip.vehicleSummary() == null ? "" : trip.vehicleSummary());
        return new TripSnapshot(trip.id(), trip.riderId(), trip.driverId(), trip.status().name(), trip.pickup(),
                trip.dropoff(), trip.fare(), trip.surgeMultiplier(), driver,
                trip.cancelledBy() == null ? null : trip.cancelledBy().name(), trip.cancelReason());
    }
}
