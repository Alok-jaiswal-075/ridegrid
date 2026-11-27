package io.github.alokjaiswal075.ridegrid.dispatch;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.OfferClosed;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.dispatch.FakeDriverClient.State;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Cancellations;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Matching;
import io.github.alokjaiswal075.ridegrid.dispatch.app.OfferResponses;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Sweeps;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.JobStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.OfferStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.OfferRepository;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static io.github.alokjaiswal075.ridegrid.dispatch.DispatchTestSupport.PICKUP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** A cancelled trip stops being dispatched, whatever stage its search was at. */
class CancellationIT extends DispatchIntegrationTest {

    @Autowired
    Cancellations cancellations;

    @Autowired
    Matching matching;

    @Autowired
    OfferResponses responses;

    @Autowired
    Sweeps sweeps;

    @Autowired
    FakeDriverClient drivers;

    @Autowired
    DispatchJobRepository jobs;

    @Autowired
    OfferRepository offers;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EventCodec codec;

    @Autowired
    KafkaTemplate<String, String> kafka;

    private DispatchTestSupport support;

    @BeforeEach
    void clean() {
        support = new DispatchTestSupport(jobs, offers, jdbc);
        support.clean();
        drivers.reset();
    }

    @Test
    void cancellingDuringAnOfferClosesItAndFreesTheDriver() {
        UUID driver = drivers.addDriverNorthOf(PICKUP, 0.3);
        DispatchJob job = support.searchingJob();
        matching.runRound(job.tripId());

        cancellations.tripCancelled(cancelled(job));

        assertThat(jobs.findById(job.tripId()).orElseThrow().status()).isEqualTo(JobStatus.CANCELLED);
        assertThat(offers.findAll()).extracting(o -> o.status()).containsExactly(OfferStatus.CANCELLED);
        assertThat(drivers.state(driver)).isEqualTo(State.AVAILABLE);
        OfferClosed closed = (OfferClosed) codec.decode(
                support.lastEventPayload(job.tripId(), EventTypes.DISPATCH_OFFER_CANCELLED)).orElseThrow().payload();
        assertThat(closed.reason()).isEqualTo("TRIP_CANCELLED");
        assertThat(closed.driverId()).as("so the driver's app can close the offer").isEqualTo(driver);
    }

    @Test
    void cancellingWhileSearchingStopsFurtherRounds() {
        DispatchJob job = support.searchingJob();
        matching.runRound(job.tripId());
        drivers.addDriverNorthOf(PICKUP, 0.3);

        cancellations.tripCancelled(cancelled(job));

        assertThat(sweeps.retryJobsDueBy(Instant.now().plus(Duration.ofMinutes(1)))).isZero();
        assertThat(offers.count()).isZero();
        assertThat(support.eventTypes(job.tripId())).isEmpty();
    }

    @Test
    void aCancelAfterTheDriverAcceptedLeavesTheAssignmentToTripService() {
        UUID driver = drivers.addDriverNorthOf(PICKUP, 0.3);
        DispatchJob job = support.searchingJob();
        matching.runRound(job.tripId());
        responses.accept(driver, offers.findAll().getFirst().id());

        cancellations.tripCancelled(cancelled(job));

        assertThat(jobs.findById(job.tripId()).orElseThrow().status()).isEqualTo(JobStatus.ASSIGNED);
        assertThat(support.eventTypes(job.tripId())).doesNotContain(EventTypes.DISPATCH_OFFER_CANCELLED);
    }

    @Test
    void aCancelledTripOnKafkaStopsItsSearch() {
        drivers.addDriverNorthOf(PICKUP, 0.3);
        DispatchJob job = support.searchingJob();
        matching.runRound(job.tripId());

        EventEnvelope<TripSnapshot> event = cancelled(job);
        kafka.send(Topics.TRIP_EVENTS, event.aggregateId(), codec.encode(event));

        await().atMost(Duration.ofSeconds(20))
                .until(() -> jobs.findById(job.tripId()).orElseThrow().status() == JobStatus.CANCELLED);
    }

    private static EventEnvelope<TripSnapshot> cancelled(DispatchJob job) {
        TripSnapshot trip = new TripSnapshot(job.tripId(), job.riderId(), null, "CANCELLED", job.pickup(),
                job.dropoff(), job.fare(), new BigDecimal("1.00"), null, "RIDER", "changed plans");
        return EventEnvelope.create(EventTypes.TRIP_CANCELLED, job.tripId().toString(), trip, Instant.now());
    }
}
