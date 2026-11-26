package io.github.alokjaiswal075.ridegrid.trip.app;

import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.messaging.outbox.OutboxWriter;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import org.springframework.stereotype.Component;

import java.util.UUID;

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

    /**
     * Re-announces how a trip ended, naming a driver who accepted too late, after the trip was already cancelled or
     * unfulfilled. driver-service only frees a driver named in a trip-end event, and the original event named none,
     * so without this the driver would stay ON_TRIP for a trip that no longer exists. The driver's app also learns
     * the trip is off.
     */
    public void recordEndForLateDriver(Trip trip, UUID lateDriverId, String eventType) {
        TripSnapshot ended = snapshot(trip);
        TripSnapshot withDriver = new TripSnapshot(ended.tripId(), ended.riderId(), lateDriverId, ended.status(),
                ended.pickup(), ended.dropoff(), ended.fare(), ended.surgeMultiplier(), ended.driver(),
                ended.cancelledBy(), ended.cancelReason());
        outbox.append(Topics.TRIP_EVENTS, trip.id().toString(), eventType, withDriver);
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
