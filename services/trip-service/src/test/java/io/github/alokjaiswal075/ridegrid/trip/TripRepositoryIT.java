package io.github.alokjaiswal075.ridegrid.trip;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import io.github.alokjaiswal075.ridegrid.trip.domain.TripStatus;
import io.github.alokjaiswal075.ridegrid.trip.infra.TripRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The trips table as Flyway builds it, including the one-active-trip rule, plus the shared messaging tables. */
class TripRepositoryIT extends TripIntegrationTest {

    @Autowired
    TripRepository trips;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void clean() {
        trips.deleteAll();
    }

    @Test
    void savesARequestedTripWithItsLockedFare() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Trip saved = trips.save(newTrip(UUID.randomUUID(), now));

        Trip found = trips.findById(saved.id()).orElseThrow();

        assertThat(found.status()).isEqualTo(TripStatus.REQUESTED);
        assertThat(found.fare()).isEqualTo(Money.inr(18_500));
        assertThat(found.surgeMultiplier()).isEqualByComparingTo("1.00");
        assertThat(found.pickup()).isEqualTo(new GeoPoint(12.9716, 77.5946));
        assertThat(found.requestedAt()).isEqualTo(now);
    }

    @Test
    void theDatabaseAllowsOneActiveTripPerRider() {
        UUID rider = UUID.randomUUID();
        trips.saveAndFlush(newTrip(rider, Instant.now()));

        assertThatThrownBy(() -> trips.saveAndFlush(newTrip(rider, Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("trips_one_active_per_rider");
    }

    @Test
    void endedTripsDoNotCountAsActive() {
        UUID rider = UUID.randomUUID();
        Trip old = trips.saveAndFlush(newTrip(rider, Instant.now()));
        jdbc.sql("UPDATE trips SET status = 'COMPLETED' WHERE id = ?").param(old.id()).update();

        trips.saveAndFlush(newTrip(rider, Instant.now()));

        assertThat(trips.count()).isEqualTo(2);
    }

    @Test
    void theOutboxAndInboxTablesExistToo() {
        assertThat(jdbc.sql("""
                        SELECT table_name FROM information_schema.tables
                        WHERE table_schema = 'public' AND table_name IN ('outbox_events', 'processed_events')
                        """).query(String.class).list())
                .containsExactlyInAnyOrder("outbox_events", "processed_events");
    }

    private static Trip newTrip(UUID rider, Instant now) {
        return Trip.request(rider, new GeoPoint(12.9716, 77.5946), new GeoPoint(12.9352, 77.6245), 6_100, 880,
                Money.inr(18_500), new BigDecimal("1.00"), now);
    }
}
