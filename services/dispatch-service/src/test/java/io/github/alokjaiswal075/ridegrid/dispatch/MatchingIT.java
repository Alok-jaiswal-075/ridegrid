package io.github.alokjaiswal075.ridegrid.dispatch;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.OfferCreated;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.dispatch.FakeDriverClient.State;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Matching;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Matching.Round;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.JobStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.OfferStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.OfferRepository;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static io.github.alokjaiswal075.ridegrid.dispatch.DispatchTestSupport.PICKUP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** One matching round: who gets the offer, and what happens when nobody can. */
class MatchingIT extends DispatchIntegrationTest {

    @Autowired
    Matching matching;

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
    void theNearestAvailableDriverIsHeldAndOfferedTheTrip() {
        UUID far = drivers.addDriverNorthOf(PICKUP, 1.0);
        UUID near = drivers.addDriverNorthOf(PICKUP, 0.5);
        DispatchJob job = support.searchingJob();

        assertThat(matching.runRound(job.tripId())).isEqualTo(Round.OFFERED);

        Offer offer = offers.findAll().getFirst();
        assertThat(offer.driverId()).isEqualTo(near);
        assertThat(offer.status()).isEqualTo(OfferStatus.PENDING);
        assertThat(offer.distanceMeters()).isCloseTo(500, within(20));
        assertThat(offer.expiresAt()).isBetween(Instant.now().plusSeconds(13), Instant.now().plusSeconds(16));
        assertThat(drivers.state(near)).isEqualTo(State.HELD);
        assertThat(drivers.lastHoldTtl(near)).as("offer time plus grace").isEqualTo(Duration.ofSeconds(20));
        assertThat(drivers.state(far)).isEqualTo(State.AVAILABLE);

        DispatchJob offering = jobs.findById(job.tripId()).orElseThrow();
        assertThat(offering.status()).isEqualTo(JobStatus.OFFERING);
        assertThat(offering.attempts()).isEqualTo(1);
        OfferCreated created = (OfferCreated) codec.decode(
                support.lastEventPayload(job.tripId(), EventTypes.DISPATCH_OFFER_CREATED)).orElseThrow().payload();
        assertThat(created.offerId()).isEqualTo(offer.id());
        assertThat(created.driverId()).isEqualTo(near);
        assertThat(created.dropoff()).isEqualTo(DispatchTestSupport.DROPOFF);
        assertThat(created.fare().amount()).isEqualTo(14_100);
    }

    @Test
    void aDriverWhoCannotBeHeldIsSkippedForTheNextOne() {
        UUID taken = drivers.addDriverNorthOf(PICKUP, 0.3);
        UUID next = drivers.addDriverNorthOf(PICKUP, 0.8);
        DispatchJob job = support.searchingJob();
        drivers.takeElsewhere(taken);

        matching.runRound(job.tripId());

        assertThat(offers.findAll()).extracting(Offer::driverId).containsExactly(next);
    }

    @Test
    void aDriverAlreadyAskedForThisTripIsNotAskedAgain() {
        UUID asked = drivers.addDriverNorthOf(PICKUP, 0.3);
        UUID other = drivers.addDriverNorthOf(PICKUP, 0.8);
        DispatchJob job = support.searchingJob();
        Offer declined = Offer.open(UUID.randomUUID(), job.tripId(), asked, 300, Instant.now(),
                Instant.now().plusSeconds(15));
        declined.decline(Instant.now());
        offers.save(declined);

        matching.runRound(job.tripId());

        assertThat(offers.findAll()).filteredOn(o -> o.status() == OfferStatus.PENDING)
                .extracting(Offer::driverId).containsExactly(other);
    }

    @Test
    void anEmptyRoundCountsAndSchedulesTheNextOne() {
        DispatchJob job = support.searchingJob();

        assertThat(matching.runRound(job.tripId())).isEqualTo(Round.NOBODY_FOUND);

        DispatchJob searching = jobs.findById(job.tripId()).orElseThrow();
        assertThat(searching.status()).isEqualTo(JobStatus.SEARCHING);
        assertThat(searching.attempts()).isEqualTo(1);
        assertThat(searching.nextAttemptAt()).isBetween(Instant.now().plusSeconds(2), Instant.now().plusSeconds(4));
        assertThat(offers.count()).isZero();
    }

    @Test
    void laterRoundsSearchFurther() {
        UUID fourKmAway = drivers.addDriverNorthOf(PICKUP, 4.0);
        DispatchJob job = support.searchingJob();

        assertThat(matching.runRound(job.tripId())).as("round 1 searches 3 km").isEqualTo(Round.NOBODY_FOUND);
        assertThat(drivers.lastRadiusKm()).isEqualTo(3.0);
        support.setAttempts(job.tripId(), 2);

        assertThat(matching.runRound(job.tripId())).as("round 3 searches 5 km").isEqualTo(Round.OFFERED);
        assertThat(drivers.lastRadiusKm()).isEqualTo(5.0);
        assertThat(drivers.state(fourKmAway)).isEqualTo(State.HELD);
    }

    @Test
    void whenDriverServiceIsDownTheRoundIsRetriedWithoutCounting() {
        drivers.addDriverNorthOf(PICKUP, 0.5);
        drivers.setDown(true);
        DispatchJob job = support.searchingJob();

        assertThat(matching.runRound(job.tripId())).isEqualTo(Round.DRIVER_SERVICE_DOWN);

        DispatchJob searching = jobs.findById(job.tripId()).orElseThrow();
        assertThat(searching.attempts()).isZero();
        assertThat(searching.nextAttemptAt()).isAfter(Instant.now());
    }

    @Test
    void aJobThatIsNotSearchingIsLeftAlone() {
        drivers.addDriverNorthOf(PICKUP, 0.5);
        drivers.addDriverNorthOf(PICKUP, 0.7);
        DispatchJob job = support.searchingJob();
        matching.runRound(job.tripId());

        assertThat(matching.runRound(job.tripId())).isEqualTo(Round.SKIPPED);
        assertThat(offers.count()).isEqualTo(1);
    }

    @Test
    void twoRoundsRacingForOneJobMakeOneOfferAndFreeTheOtherDriver() throws Exception {
        UUID first = drivers.addDriverNorthOf(PICKUP, 0.4);
        UUID second = drivers.addDriverNorthOf(PICKUP, 0.6);
        DispatchJob job = support.searchingJob();

        CountDownLatch start = new CountDownLatch(1);
        List<Future<Round>> rounds = new ArrayList<>();
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 2; i++) {
                rounds.add(threads.submit(() -> {
                    start.await();
                    return matching.runRound(job.tripId());
                }));
            }
            start.countDown();
        }

        List<Round> outcomes = new ArrayList<>();
        for (Future<Round> round : rounds) {
            outcomes.add(round.get());
        }
        assertThat(outcomes).containsOnlyOnce(Round.OFFERED);
        assertThat(offers.count()).isEqualTo(1);
        UUID offered = offers.findAll().getFirst().driverId();
        UUID other = offered.equals(first) ? second : first;
        assertThat(drivers.state(offered)).isEqualTo(State.HELD);
        assertThat(drivers.state(other)).as("the losing round released its driver").isEqualTo(State.AVAILABLE);
    }

    @Test
    void aRequestedTripOnKafkaLeadsToAnOfferEvent() {
        UUID driver = drivers.addDriverNorthOf(PICKUP, 0.5);
        EventEnvelope<TripSnapshot> requested = JobStartIT.requested(UUID.randomUUID());

        kafka.send(Topics.TRIP_EVENTS, requested.aggregateId(), codec.encode(requested));

        ConsumerRecord<String, String> record = KafkaTestRecords.awaitRecord(Topics.DISPATCH_EVENTS,
                r -> requested.aggregateId().equals(r.key()));
        EventEnvelope<?> event = codec.decode(record.value()).orElseThrow();
        assertThat(event.eventType()).isEqualTo(EventTypes.DISPATCH_OFFER_CREATED);
        assertThat(((OfferCreated) event.payload()).driverId()).isEqualTo(driver);
    }
}
