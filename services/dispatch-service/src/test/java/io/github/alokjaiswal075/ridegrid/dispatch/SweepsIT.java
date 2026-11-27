package io.github.alokjaiswal075.ridegrid.dispatch;

import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.OfferClosed;
import io.github.alokjaiswal075.ridegrid.dispatch.FakeDriverClient.State;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Matching;
import io.github.alokjaiswal075.ridegrid.dispatch.app.OfferClosedException;
import io.github.alokjaiswal075.ridegrid.dispatch.app.OfferResponses;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Sweeps;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.JobStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.OfferStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.OfferRepository;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static io.github.alokjaiswal075.ridegrid.dispatch.DispatchTestSupport.PICKUP;
import static org.assertj.core.api.Assertions.assertThat;

/** Offers that time out, jobs whose next round is due, and an accept racing the expiry. */
class SweepsIT extends DispatchIntegrationTest {

    private static final Duration LATER = Duration.ofMinutes(1);

    @Autowired
    Sweeps sweeps;

    @Autowired
    Matching matching;

    @Autowired
    OfferResponses responses;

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

    private DispatchTestSupport support;

    @BeforeEach
    void clean() {
        support = new DispatchTestSupport(jobs, offers, jdbc);
        support.clean();
        drivers.reset();
    }

    @Test
    void anUnansweredOfferExpiresAndTheNextDriverIsAsked() {
        UUID silent = drivers.addDriverNorthOf(PICKUP, 0.3);
        UUID next = drivers.addDriverNorthOf(PICKUP, 0.8);
        DispatchJob job = support.searchingJob();
        matching.runRound(job.tripId());
        Offer first = offers.findAll().getFirst();

        assertThat(sweeps.expireOffersDueBy(Instant.now().plus(LATER))).isEqualTo(1);

        assertThat(offers.findById(first.id()).orElseThrow().status()).isEqualTo(OfferStatus.EXPIRED);
        OfferClosed closed = (OfferClosed) codec.decode(
                support.lastEventPayload(job.tripId(), EventTypes.DISPATCH_OFFER_EXPIRED)).orElseThrow().payload();
        assertThat(closed.reason()).isEqualTo("EXPIRED");
        assertThat(closed.driverId()).isEqualTo(silent);
        assertThat(drivers.state(silent)).as("released").isEqualTo(State.AVAILABLE);
        assertThat(drivers.state(next)).as("asked next").isEqualTo(State.HELD);
        assertThat(jobs.findById(job.tripId()).orElseThrow().attempts()).isEqualTo(2);
    }

    @Test
    void anOfferStillInsideItsTimeIsLeftAlone() {
        drivers.addDriverNorthOf(PICKUP, 0.3);
        DispatchJob job = support.searchingJob();
        matching.runRound(job.tripId());

        assertThat(sweeps.expireOffers()).isZero();
        assertThat(offers.findAll()).extracting(Offer::status).containsExactly(OfferStatus.PENDING);
    }

    @Test
    void aJobWhoseNextRoundIsDueGetsItsRound() {
        DispatchJob job = support.searchingJob();
        matching.runRound(job.tripId());
        UUID arrived = drivers.addDriverNorthOf(PICKUP, 0.5);

        assertThat(sweeps.retryJobs()).as("not due yet: the retry delay is 3 s").isZero();
        assertThat(sweeps.retryJobsDueBy(Instant.now().plus(LATER))).isEqualTo(1);

        assertThat(drivers.state(arrived)).isEqualTo(State.HELD);
        assertThat(jobs.findById(job.tripId()).orElseThrow().status()).isEqualTo(JobStatus.OFFERING);
    }

    @Test
    void twoSweepersAtOnceRunOneRound() throws Exception {
        drivers.addDriverNorthOf(PICKUP, 0.4);
        drivers.addDriverNorthOf(PICKUP, 0.6);
        support.searchingJob();

        List<Integer> claimed = race(2, () -> sweeps.retryJobsDueBy(Instant.now().plus(LATER)));

        assertThat(claimed.stream().mapToInt(Integer::intValue).sum()).isEqualTo(1);
        assertThat(offers.count()).isEqualTo(1);
    }

    /**
     * Each run gives one side a 50 ms head start, alternating, so both orders happen: when accept takes the row
     * first, the sweep must skip it (SKIP LOCKED); when the sweep takes it first, accept must wait for the lock and
     * then find the offer closed. Either way the offer ends exactly once.
     */
    @Test
    void anAcceptRacingTheExpiryEndsTheOfferExactlyOnce() throws Exception {
        int acceptWins = 0;
        int expiryWins = 0;
        for (int i = 0; i < 10; i++) {
            boolean acceptFirst = i % 2 == 0;
            support.clean();
            drivers.reset();
            drivers.setConfirmDelayMillis(150);
            UUID driver = drivers.addDriverNorthOf(PICKUP, 0.3);
            DispatchJob job = support.searchingJob();
            matching.runRound(job.tripId());
            UUID offerId = offers.findAll().getFirst().id();

            CountDownLatch start = new CountDownLatch(1);
            Future<Boolean> accepted;
            Future<Integer> expired;
            try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
                accepted = threads.submit(() -> {
                    start.await();
                    Thread.sleep(acceptFirst ? 0 : 50);
                    try {
                        responses.accept(driver, offerId);
                        return true;
                    } catch (OfferClosedException e) {
                        return false;
                    }
                });
                expired = threads.submit(() -> {
                    start.await();
                    Thread.sleep(acceptFirst ? 50 : 0);
                    return sweeps.expireOffersDueBy(Instant.now().plus(LATER));
                });
                start.countDown();
            }

            OfferStatus outcome = offers.findById(offerId).orElseThrow().status();
            List<String> events = support.eventTypes(job.tripId());
            if (accepted.get()) {
                acceptWins++;
                assertThat(outcome).isEqualTo(OfferStatus.ACCEPTED);
                assertThat(expired.get()).as("the sweep skipped the locked offer").isZero();
                assertThat(events).contains(EventTypes.DISPATCH_DRIVER_ASSIGNED)
                        .doesNotContain(EventTypes.DISPATCH_OFFER_EXPIRED);
                assertThat(drivers.state(driver)).isEqualTo(State.ON_TRIP);
            } else {
                expiryWins++;
                assertThat(outcome).isEqualTo(OfferStatus.EXPIRED);
                assertThat(expired.get()).isEqualTo(1);
                assertThat(events).contains(EventTypes.DISPATCH_OFFER_EXPIRED)
                        .doesNotContain(EventTypes.DISPATCH_DRIVER_ASSIGNED);
                assertThat(drivers.state(driver)).isEqualTo(State.AVAILABLE);
            }
        }
        assertThat(acceptWins).as("accept won some runs").isPositive();
        assertThat(expiryWins).as("expiry won some runs").isPositive();
    }

    private static <T> List<T> race(int copies, Callable<T> call) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < copies; i++) {
                futures.add(threads.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
        }
        List<T> results = new ArrayList<>();
        for (Future<T> future : futures) {
            results.add(future.get());
        }
        return results;
    }
}
