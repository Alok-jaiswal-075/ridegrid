package io.github.alokjaiswal075.ridegrid.trip.app;

import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.trip.domain.CancelledBy;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import io.github.alokjaiswal075.ridegrid.trip.infra.TripRepository;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * The trip's participants moving it along: the driver reports arrival, start and drop-off, and the rider or driver
 * can cancel before the ride starts. Each move and its event share one transaction, and the trip's version column
 * makes a move that raced another one fail instead of overwriting it.
 */
@Service
public class TripProgress {

    private final TripRepository trips;
    private final TripEvents events;
    private final Clock clock;

    public TripProgress(TripRepository trips, TripEvents events, Clock clock) {
        this.trips = trips;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public Trip arrived(Caller caller, UUID tripId) {
        Trip trip = participantTrip(caller, tripId);
        trip.markArrived(caller.userId(), clock.instant());
        events.record(trip, EventTypes.TRIP_DRIVER_ARRIVED);
        return trip;
    }

    @Transactional
    public Trip start(Caller caller, UUID tripId) {
        Trip trip = participantTrip(caller, tripId);
        trip.start(caller.userId(), clock.instant());
        events.record(trip, EventTypes.TRIP_STARTED);
        return trip;
    }

    @Transactional
    public Trip complete(Caller caller, UUID tripId) {
        Trip trip = participantTrip(caller, tripId);
        trip.complete(caller.userId(), clock.instant());
        events.record(trip, EventTypes.TRIP_COMPLETED);
        return trip;
    }

    /** The rider or the assigned driver; recorded as cancelled by whichever of them asked. */
    @Transactional
    public Trip cancel(Caller caller, UUID tripId, String reason) {
        Trip trip = participantTrip(caller, tripId);
        CancelledBy by = trip.isRider(caller.userId()) ? CancelledBy.RIDER : CancelledBy.DRIVER;
        trip.cancel(by, reason, clock.instant());
        events.record(trip, EventTypes.TRIP_CANCELLED);
        return trip;
    }

    /** Someone outside the trip gets 404, the same answer as for a trip that doesn't exist. */
    private Trip participantTrip(Caller caller, UUID tripId) {
        return trips.findById(tripId)
                .filter(trip -> trip.isRider(caller.userId()) || trip.isDriver(caller.userId()))
                .orElseThrow(() -> ApiException.notFound(TripQueries.TRIP_NOT_FOUND, "No such trip"));
    }
}
