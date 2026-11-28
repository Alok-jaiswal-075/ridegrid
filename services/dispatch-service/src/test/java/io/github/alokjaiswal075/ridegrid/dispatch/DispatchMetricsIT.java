package io.github.alokjaiswal075.ridegrid.dispatch;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Cancellations;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Matching;
import io.github.alokjaiswal075.ridegrid.dispatch.app.OfferResponses;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Sweeps;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.OfferStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.OfferRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static io.github.alokjaiswal075.ridegrid.dispatch.DispatchTestSupport.PICKUP;
import static org.assertj.core.api.Assertions.assertThat;

/** What the dashboard reads from dispatch: how offers end, and how long riders wait for a driver. */
class DispatchMetricsIT extends DispatchIntegrationTest {

    @Autowired
    MeterRegistry registry;

    @Autowired
    Matching matching;

    @Autowired
    OfferResponses responses;

    @Autowired
    Sweeps sweeps;

    @Autowired
    Cancellations cancellations;

    @Autowired
    FakeDriverClient drivers;

    @Autowired
    DispatchJobRepository jobs;

    @Autowired
    OfferRepository offers;

    @Autowired
    JdbcClient jdbc;

    private DispatchTestSupport support;

    @BeforeEach
    void clean() {
        support = new DispatchTestSupport(jobs, offers, jdbc);
        support.clean();
        drivers.reset();
    }

    @Test
    void anAcceptIsCountedAndTimedFromTheRidersRequest() {
        UUID driver = drivers.addDriverNorthOf(PICKUP, 0.3);
        DispatchJob job = support.searchingJob();
        jdbc.sql("UPDATE dispatch_jobs SET requested_at = now() - interval '5 seconds' WHERE trip_id = ?")
                .param(job.tripId()).update();
        matching.runRound(job.tripId());
        Timer timer = registry.get("ridegrid.dispatch.time.to.assign").timer();
        long before = timer.count();
        double acceptedBefore = offersEnded("accepted");

        responses.accept(driver, openOffer().id());

        assertThat(timer.count()).isEqualTo(before + 1);
        assertThat(timer.max(TimeUnit.SECONDS)).as("measured from the request, not the offer").isGreaterThan(4.5);
        assertThat(offersEnded("accepted")).isEqualTo(acceptedBefore + 1);
    }

    @Test
    void declinedExpiredAndCancelledOffersAreCountedByOutcome() {
        drivers.addDriverNorthOf(PICKUP, 0.3);
        drivers.addDriverNorthOf(PICKUP, 0.6);
        drivers.addDriverNorthOf(PICKUP, 0.9);
        DispatchJob job = support.searchingJob();
        double declined = offersEnded("declined");
        double expired = offersEnded("expired");
        double cancelled = offersEnded("cancelled");

        matching.runRound(job.tripId());
        Offer first = openOffer();
        responses.decline(first.driverId(), first.id());
        sweeps.expireOffersDueBy(Instant.now().plus(Duration.ofMinutes(1)));
        cancellations.tripCancelled(EventEnvelope.create(EventTypes.TRIP_CANCELLED, job.tripId().toString(),
                new TripSnapshot(job.tripId(), job.riderId(), null, "CANCELLED", job.pickup(), job.dropoff(),
                        job.fare(), new BigDecimal("1.00"), null, "RIDER", null), Instant.now()));

        assertThat(offersEnded("declined")).isEqualTo(declined + 1);
        assertThat(offersEnded("expired")).isEqualTo(expired + 1);
        assertThat(offersEnded("cancelled")).isEqualTo(cancelled + 1);
    }

    @Test
    void everyOutcomeIsReportedFromStartupSoTheFirstOneCounts() {
        assertThat(registry.find("ridegrid.offers").counters())
                .map(counter -> counter.getId().getTag("outcome"))
                .containsExactlyInAnyOrder("accepted", "declined", "expired", "cancelled", "hold_lost");
    }

    private double offersEnded(String outcome) {
        var counter = registry.find("ridegrid.offers").tag("outcome", outcome).counter();
        return counter == null ? 0 : counter.count();
    }

    private Offer openOffer() {
        return offers.findAll().stream().filter(o -> o.status() == OfferStatus.PENDING).findFirst().orElseThrow();
    }
}
