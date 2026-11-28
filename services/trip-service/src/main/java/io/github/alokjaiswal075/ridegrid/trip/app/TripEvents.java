package io.github.alokjaiswal075.ridegrid.trip.app;

import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.messaging.outbox.OutboxWriter;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.UUID;

/**
 * Records a {@code trip.*} event for a change, in the transaction that made it. The outbox publisher sends it to
 * Kafka afterwards, keyed by trip id, so every consumer sees one trip's events in order.
 *
 * <p>It also counts the change in {@code ridegrid_trips_total{event}}, once the transaction commits, so a change that
 * rolled back (a refused second trip, a lost race) never shows on the dashboard.
 */
@Component
public class TripEvents {

    /**
     * Every event type the counter can carry. Each one is registered at zero on startup: Prometheus computes a rate
     * from the difference between scrapes, so a series that first appears already at 1 would hide the first event.
     */
    private static final List<String> COUNTED_EVENTS = List.of(EventTypes.TRIP_REQUESTED,
            EventTypes.TRIP_DRIVER_ASSIGNED, EventTypes.TRIP_DRIVER_ARRIVED, EventTypes.TRIP_STARTED,
            EventTypes.TRIP_COMPLETED, EventTypes.TRIP_CANCELLED, EventTypes.TRIP_UNFULFILLED);

    private final OutboxWriter outbox;
    private final MeterRegistry registry;

    public TripEvents(OutboxWriter outbox, MeterRegistry registry) {
        this.outbox = outbox;
        this.registry = registry;
        COUNTED_EVENTS.forEach(this::counter);
    }

    /** @param eventType one of the {@code EventTypes.TRIP_*} constants */
    public void record(Trip trip, String eventType) {
        outbox.append(Topics.TRIP_EVENTS, trip.id().toString(), eventType, snapshot(trip));
        countAfterCommit(eventType);
    }

    private void countAfterCommit(String eventType) {
        Counter counter = counter(eventType);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                counter.increment();
            }
        });
    }

    /** The registry returns the meter already registered for this name and tag, so this creates each one only once. */
    private Counter counter(String eventType) {
        return Counter.builder("ridegrid.trips")
                .description("Trip lifecycle events, counted when they commit")
                .tag("event", eventType)
                .register(registry);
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
