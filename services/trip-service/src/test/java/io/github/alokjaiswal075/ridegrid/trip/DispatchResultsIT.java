package io.github.alokjaiswal075.ridegrid.trip;

import io.github.alokjaiswal075.ridegrid.contracts.DispatchFailed;
import io.github.alokjaiswal075.ridegrid.contracts.DriverAssigned;
import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventPayload;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import io.github.alokjaiswal075.ridegrid.trip.app.DispatchResults;
import io.github.alokjaiswal075.ridegrid.trip.app.Quotes;
import io.github.alokjaiswal075.ridegrid.trip.app.TripRequests;
import io.github.alokjaiswal075.ridegrid.trip.domain.CancelledBy;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import io.github.alokjaiswal075.ridegrid.trip.domain.TripStatus;
import io.github.alokjaiswal075.ridegrid.trip.infra.TripRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** dispatch.driver-assigned and dispatch.failed, applied once and only to a trip still waiting. */
class DispatchResultsIT extends TripIntegrationTest {

    private static final DriverInfo RAVI = new DriverInfo("Ravi", "White Maruti Dzire · KA01AB1234");

    @Autowired
    DispatchResults results;

    @Autowired
    TripRequests requests;

    @Autowired
    Quotes quotes;

    @Autowired
    TripRepository trips;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    EventCodec codec;

    @Autowired
    TransactionTemplate transactions;

    private final UUID rider = UUID.randomUUID();
    private final UUID driver = UUID.randomUUID();
    private Trip trip;

    @BeforeEach
    void aRequestedTrip() {
        trips.deleteAll();
        UUID quote = quotes.quote(rider, new GeoPoint(12.9756, 77.6050), new GeoPoint(12.9352, 77.6245)).quoteId();
        trip = requests.request(rider, UUID.randomUUID().toString(), quote).trip();
    }

    @Test
    void anAssignmentGivesTheTripItsDriverAndAnnouncesIt() {
        results.apply(assigned());

        Trip assigned = trips.findById(trip.id()).orElseThrow();
        assertThat(assigned.status()).isEqualTo(TripStatus.DRIVER_ASSIGNED);
        assertThat(assigned.driverId()).isEqualTo(driver);
        assertThat(assigned.driverName()).isEqualTo("Ravi");
        assertThat(assigned.vehicleSummary()).isEqualTo("White Maruti Dzire · KA01AB1234");
        assertThat(eventsOfType(EventTypes.TRIP_DRIVER_ASSIGNED)).isEqualTo(1);
    }

    @Test
    void aRedeliveredAssignmentIsAppliedOnce() {
        EventEnvelope<DriverAssigned> event = assigned();

        assertThat(results.apply(event)).isTrue();
        assertThat(results.apply(event)).isFalse();

        assertThat(eventsOfType(EventTypes.TRIP_DRIVER_ASSIGNED)).isEqualTo(1);
    }

    @Test
    void anAssignmentForATripTheRiderCancelledIsIgnored() {
        transactions.executeWithoutResult(status -> trips.findById(trip.id()).orElseThrow()
                .cancel(CancelledBy.RIDER, "changed plans", Instant.now()));

        results.apply(assigned());

        Trip cancelled = trips.findById(trip.id()).orElseThrow();
        assertThat(cancelled.status()).isEqualTo(TripStatus.CANCELLED);
        assertThat(cancelled.driverId()).isNull();
        assertThat(eventsOfType(EventTypes.TRIP_DRIVER_ASSIGNED)).isZero();
    }

    @Test
    void aDriverWhoAcceptedTooLateIsToldTheTripEnded() {
        transactions.executeWithoutResult(status -> trips.findById(trip.id()).orElseThrow()
                .cancel(CancelledBy.RIDER, "changed plans", Instant.now()));

        results.apply(assigned());

        // driver-service frees a driver named in a trip-end event; the rider's own cancel event named nobody
        String payload = jdbc.sql("""
                        SELECT payload::text FROM outbox_events
                        WHERE aggregate_id = ? AND event_type = ? ORDER BY position DESC LIMIT 1
                        """)
                .param(trip.id().toString()).param(EventTypes.TRIP_CANCELLED)
                .query(String.class).single();
        TripSnapshot announced = (TripSnapshot) codec.decode(payload).orElseThrow().payload();
        assertThat(announced.driverId()).isEqualTo(driver);
        assertThat(announced.status()).isEqualTo("CANCELLED");
    }

    @Test
    void whenDispatchGivesUpTheTripIsUnfulfilled() {
        results.apply(envelope(EventTypes.DISPATCH_FAILED, new DispatchFailed(trip.id(), rider, "MAX_ATTEMPTS")));

        assertThat(trips.findById(trip.id()).orElseThrow().status()).isEqualTo(TripStatus.UNFULFILLED);
        assertThat(eventsOfType(EventTypes.TRIP_UNFULFILLED)).isEqualTo(1);
    }

    @Test
    void anAssignmentArrivingOverKafkaIsApplied() {
        EventEnvelope<DriverAssigned> event = assigned();

        kafka.send(Topics.DISPATCH_EVENTS, trip.id().toString(), codec.encode(event));

        await().atMost(Duration.ofSeconds(20))
                .until(() -> trips.findById(trip.id()).orElseThrow().status() == TripStatus.DRIVER_ASSIGNED);
    }

    @Test
    void anEventForAnUnknownTripIsSkippedWithoutBlockingTheNextOne() {
        UUID unknown = UUID.randomUUID();
        var stray = envelope(EventTypes.DISPATCH_DRIVER_ASSIGNED,
                new DriverAssigned(unknown, rider, UUID.randomUUID(), driver, RAVI));

        kafka.send(Topics.DISPATCH_EVENTS, unknown.toString(), codec.encode(stray));
        kafka.send(Topics.DISPATCH_EVENTS, trip.id().toString(), codec.encode(assigned()));

        await().atMost(Duration.ofSeconds(20))
                .until(() -> trips.findById(trip.id()).orElseThrow().status() == TripStatus.DRIVER_ASSIGNED);
    }

    private EventEnvelope<DriverAssigned> assigned() {
        return envelope(EventTypes.DISPATCH_DRIVER_ASSIGNED,
                new DriverAssigned(trip.id(), rider, UUID.randomUUID(), driver, RAVI));
    }

    private <P extends EventPayload> EventEnvelope<P> envelope(String type, P payload) {
        return EventEnvelope.create(type, trip.id().toString(), payload, Instant.now());
    }

    private int eventsOfType(String eventType) {
        return jdbc.sql("SELECT count(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = ?")
                .param(trip.id().toString())
                .param(eventType)
                .query(Integer.class)
                .single();
    }
}
