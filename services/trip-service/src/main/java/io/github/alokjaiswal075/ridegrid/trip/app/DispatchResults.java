package io.github.alokjaiswal075.ridegrid.trip.app;

import io.github.alokjaiswal075.ridegrid.contracts.DispatchFailed;
import io.github.alokjaiswal075.ridegrid.contracts.DriverAssigned;
import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.messaging.inbox.InboxHandler;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import io.github.alokjaiswal075.ridegrid.trip.domain.TripStatus;
import io.github.alokjaiswal075.ridegrid.trip.infra.TripRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * Applies what dispatch decided: a driver accepted, or nobody could be found. Each event takes effect once (the
 * inbox), and only on a trip still waiting for a driver: if the rider cancelled in the meantime, the assignment is
 * ignored, and driver-service frees the driver when it sees the cancellation.
 */
@Service
public class DispatchResults {

    static final String CONSUMER = "trip-service";

    private static final Logger log = LoggerFactory.getLogger(DispatchResults.class);

    private final InboxHandler inbox;
    private final TripRepository trips;
    private final TripEvents events;
    private final Clock clock;

    public DispatchResults(InboxHandler inbox, TripRepository trips, TripEvents events, Clock clock) {
        this.inbox = inbox;
        this.trips = trips;
        this.events = events;
        this.clock = clock;
    }

    /** @return false if this event was applied before (a redelivery) */
    public boolean apply(EventEnvelope<?> envelope) {
        return inbox.handleOnce(CONSUMER, envelope.eventId(), () -> {
            switch (envelope.payload()) {
                case DriverAssigned assigned -> assign(assigned);
                case DispatchFailed failed -> giveUp(failed);
                default -> {
                    // Offer events are for drivers and the notification service, not for the trip
                }
            }
        });
    }

    private void assign(DriverAssigned assigned) {
        findWaiting(assigned.tripId(), "driver assignment").ifPresent(trip -> {
            trip.assignDriver(assigned.driverId(), assigned.driver().name(), assigned.driver().vehicle(),
                    clock.instant());
            events.record(trip, EventTypes.TRIP_DRIVER_ASSIGNED);
            log.info("Trip {} assigned to driver {}", trip.id(), assigned.driverId());
        });
    }

    private void giveUp(DispatchFailed failed) {
        findWaiting(failed.tripId(), "dispatch failure").ifPresent(trip -> {
            trip.markUnfulfilled(clock.instant());
            events.record(trip, EventTypes.TRIP_UNFULFILLED);
            log.info("Trip {} unfulfilled: {}", trip.id(), failed.reason());
        });
    }

    /** The trip if it is still REQUESTED; otherwise the result came too late and is logged and dropped. */
    private Optional<Trip> findWaiting(UUID tripId, String what) {
        Optional<Trip> trip = trips.findById(tripId);
        if (trip.isEmpty()) {
            log.warn("Ignoring {} for unknown trip {}", what, tripId);
            return Optional.empty();
        }
        if (trip.get().status() != TripStatus.REQUESTED) {
            log.info("Ignoring {} for trip {}: it is already {}", what, tripId, trip.get().status());
            return Optional.empty();
        }
        return trip;
    }
}
