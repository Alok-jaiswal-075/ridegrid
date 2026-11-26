package io.github.alokjaiswal075.ridegrid.trip;

import io.github.alokjaiswal075.ridegrid.contracts.DriverAssigned;
import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.security.Role;
import io.github.alokjaiswal075.ridegrid.trip.app.DispatchResults;
import io.github.alokjaiswal075.ridegrid.trip.app.Quotes;
import io.github.alokjaiswal075.ridegrid.trip.app.StaleTrips;
import io.github.alokjaiswal075.ridegrid.trip.app.TripProgress;
import io.github.alokjaiswal075.ridegrid.trip.app.TripRequests;
import io.github.alokjaiswal075.ridegrid.trip.domain.CancelledBy;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import io.github.alokjaiswal075.ridegrid.trip.domain.TripStatus;
import io.github.alokjaiswal075.ridegrid.trip.infra.TripRepository;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Every trip ends: the sweep cancels trips that stopped moving, and only those. */
class StaleTripsIT extends TripIntegrationTest {

    private static final GeoPoint FROM = new GeoPoint(12.9756, 77.6050);
    private static final GeoPoint TO = new GeoPoint(12.9352, 77.6245);

    @Autowired
    StaleTrips staleTrips;

    @Autowired
    TripRequests requests;

    @Autowired
    TripProgress progress;

    @Autowired
    DispatchResults results;

    @Autowired
    Quotes quotes;

    @Autowired
    TripRepository trips;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void clean() {
        trips.deleteAll();
    }

    @Test
    void aTripWaitingTooLongForADriverIsCancelledBySystem() {
        UUID stuck = requested();
        UUID fresh = requested();
        lastChangedMinutesAgo(stuck, 11);
        lastChangedMinutesAgo(fresh, 5);

        assertThat(staleTrips.cancelStuckTrips()).containsExactly(stuck);

        Trip cancelled = trips.findById(stuck).orElseThrow();
        assertThat(cancelled.status()).isEqualTo(TripStatus.CANCELLED);
        assertThat(cancelled.cancelledBy()).isEqualTo(CancelledBy.SYSTEM);
        assertThat(lastEvent(stuck)).isEqualTo(EventTypes.TRIP_CANCELLED);
        assertThat(trips.findById(fresh).orElseThrow().status()).isEqualTo(TripStatus.REQUESTED);
    }

    @Test
    void aDriverWhoNeverStartsTheTripHasItCancelledAfterThirtyMinutes() {
        UUID assigned = assigned();
        UUID arrived = assigned();
        progress.arrived(driverOf(arrived), arrived);
        lastChangedMinutesAgo(assigned, 31);
        lastChangedMinutesAgo(arrived, 31);

        assertThat(staleTrips.cancelStuckTrips()).containsExactlyInAnyOrder(assigned, arrived);
    }

    @Test
    void aLongRideIsReportedButNeverChanged() {
        UUID riding = assigned();
        Caller driver = driverOf(riding);
        progress.arrived(driver, riding);
        progress.start(driver, riding);
        lastChangedMinutesAgo(riding, 4 * 60);

        assertThat(staleTrips.cancelStuckTrips()).isEmpty();
        assertThat(staleTrips.reportLongRides()).containsExactly(riding);
        assertThat(trips.findById(riding).orElseThrow().status()).isEqualTo(TripStatus.IN_PROGRESS);
    }

    private UUID requested() {
        UUID rider = UUID.randomUUID();
        return requests.request(rider, "key", quotes.quote(rider, FROM, TO).quoteId()).trip().id();
    }

    private UUID assigned() {
        UUID tripId = requested();
        Trip trip = trips.findById(tripId).orElseThrow();
        results.apply(EventEnvelope.create(EventTypes.DISPATCH_DRIVER_ASSIGNED, tripId.toString(),
                new DriverAssigned(tripId, trip.riderId(), UUID.randomUUID(), UUID.randomUUID(),
                        new DriverInfo("Ravi", "White Maruti Dzire · KA01AB1234")), Instant.now()));
        return tripId;
    }

    private Caller driverOf(UUID tripId) {
        return new Caller(trips.findById(tripId).orElseThrow().driverId(), Role.DRIVER, "Ravi");
    }

    private void lastChangedMinutesAgo(UUID tripId, int minutes) {
        jdbc.sql("UPDATE trips SET updated_at = now() - make_interval(mins => ?) WHERE id = ?")
                .param(minutes).param(tripId).update();
    }

    private String lastEvent(UUID tripId) {
        return jdbc.sql("SELECT event_type FROM outbox_events WHERE aggregate_id = ? ORDER BY position DESC LIMIT 1")
                .param(tripId.toString()).query(String.class).single();
    }
}
