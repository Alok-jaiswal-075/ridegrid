package io.github.alokjaiswal075.ridegrid.dispatch;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.OfferRepository;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Shared setup for the dispatch ITs: clean tables, a searching job, and reading what the outbox recorded. */
final class DispatchTestSupport {

    static final GeoPoint PICKUP = new GeoPoint(12.9756, 77.6050);
    static final GeoPoint DROPOFF = new GeoPoint(12.9352, 77.6245);

    private final DispatchJobRepository jobs;
    private final OfferRepository offers;
    private final JdbcClient jdbc;

    DispatchTestSupport(DispatchJobRepository jobs, OfferRepository offers, JdbcClient jdbc) {
        this.jobs = jobs;
        this.offers = offers;
        this.jdbc = jdbc;
    }

    void clean() {
        offers.deleteAll();
        jobs.deleteAll();
    }

    /** A job ready for its first round (no claim on it). */
    DispatchJob searchingJob() {
        Instant now = Instant.now();
        return jobs.save(DispatchJob.start(UUID.randomUUID(), UUID.randomUUID(), PICKUP, DROPOFF, Money.inr(14_100),
                now, now, now));
    }

    List<String> eventTypes(UUID tripId) {
        return jdbc.sql("SELECT event_type FROM outbox_events WHERE aggregate_id = ? ORDER BY position")
                .param(tripId.toString()).query(String.class).list();
    }

    String lastEventPayload(UUID tripId, String eventType) {
        return jdbc.sql("""
                        SELECT payload::text FROM outbox_events WHERE aggregate_id = ? AND event_type = ?
                        ORDER BY position DESC LIMIT 1
                        """)
                .param(tripId.toString()).param(eventType).query(String.class).single();
    }

    void setAttempts(UUID tripId, int attempts) {
        jdbc.sql("UPDATE dispatch_jobs SET attempts = ? WHERE trip_id = ?").param(attempts).param(tripId).update();
    }
}
