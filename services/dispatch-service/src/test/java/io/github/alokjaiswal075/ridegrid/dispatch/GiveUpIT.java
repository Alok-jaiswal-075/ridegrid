package io.github.alokjaiswal075.ridegrid.dispatch;

import io.github.alokjaiswal075.ridegrid.contracts.DispatchFailed;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Matching;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Matching.Round;
import io.github.alokjaiswal075.ridegrid.dispatch.app.OfferResponses;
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

import java.util.ArrayList;
import java.util.List;

import static io.github.alokjaiswal075.ridegrid.dispatch.DispatchTestSupport.PICKUP;
import static org.assertj.core.api.Assertions.assertThat;

/** Every search ends: five rounds or ninety seconds, then dispatch.failed. */
class GiveUpIT extends DispatchIntegrationTest {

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
    void withNobodyNearbyTheSearchStopsAfterFiveRounds() {
        DispatchJob job = support.searchingJob();

        List<Round> rounds = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            rounds.add(matching.runRound(job.tripId()));
        }

        assertThat(rounds).containsExactly(Round.NOBODY_FOUND, Round.NOBODY_FOUND, Round.NOBODY_FOUND,
                Round.NOBODY_FOUND, Round.NOBODY_FOUND, Round.GAVE_UP);
        assertFailedWith(job, "MAX_ATTEMPTS");
        assertThat(matching.runRound(job.tripId())).as("a failed job stays failed").isEqualTo(Round.SKIPPED);
    }

    @Test
    void fiveDriversDecliningEndTheSearch() {
        for (int i = 1; i <= 6; i++) {
            drivers.addDriverNorthOf(PICKUP, 0.2 * i);
        }
        DispatchJob job = support.searchingJob();
        matching.runRound(job.tripId());

        for (int i = 0; i < 5; i++) {
            Offer open = offers.findAll().stream().filter(o -> o.status() == OfferStatus.PENDING).findFirst()
                    .orElseThrow();
            responses.decline(open.driverId(), open.id());
        }

        assertFailedWith(job, "MAX_ATTEMPTS");
        assertThat(offers.findAll()).as("the sixth driver is never asked")
                .hasSize(5).allMatch(o -> o.status() == OfferStatus.DECLINED);
    }

    @Test
    void aSearchOlderThanNinetySecondsStops() {
        drivers.addDriverNorthOf(PICKUP, 0.3);
        DispatchJob job = support.searchingJob();
        jdbc.sql("UPDATE dispatch_jobs SET created_at = now() - interval '91 seconds' WHERE trip_id = ?")
                .param(job.tripId()).update();

        assertThat(matching.runRound(job.tripId())).isEqualTo(Round.GAVE_UP);

        assertFailedWith(job, "MAX_SEARCH_TIME");
        assertThat(offers.count()).as("no offer once the time is up").isZero();
    }

    private void assertFailedWith(DispatchJob job, String reason) {
        assertThat(jobs.findById(job.tripId()).orElseThrow().status()).isEqualTo(JobStatus.FAILED);
        DispatchFailed failed = (DispatchFailed) codec.decode(
                support.lastEventPayload(job.tripId(), EventTypes.DISPATCH_FAILED)).orElseThrow().payload();
        assertThat(failed.reason()).isEqualTo(reason);
        assertThat(failed.riderId()).isEqualTo(job.riderId());
    }
}
