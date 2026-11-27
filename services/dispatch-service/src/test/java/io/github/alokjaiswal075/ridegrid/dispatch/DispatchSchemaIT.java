package io.github.alokjaiswal075.ridegrid.dispatch;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.JobStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.OfferRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The jobs and offers tables, and the rules the database enforces on offers. */
class DispatchSchemaIT extends DispatchIntegrationTest {

    @Autowired
    DispatchJobRepository jobs;

    @Autowired
    OfferRepository offers;

    private DispatchJob job;

    @BeforeEach
    void aJob() {
        offers.deleteAll();
        jobs.deleteAll();
        Instant now = Instant.now();
        job = jobs.save(DispatchJob.start(UUID.randomUUID(), UUID.randomUUID(), new GeoPoint(12.97, 77.59),
                new GeoPoint(12.93, 77.62), Money.inr(14_100), now, now, now.plusSeconds(10)));
    }

    @Test
    void aJobStartsSearchingWithNoAttempts() {
        DispatchJob found = jobs.findById(job.tripId()).orElseThrow();

        assertThat(found.status()).isEqualTo(JobStatus.SEARCHING);
        assertThat(found.attempts()).isZero();
        assertThat(found.fare()).isEqualTo(Money.inr(14_100));
    }

    @Test
    void aTripHasAtMostOneOpenOffer() {
        offers.saveAndFlush(offer(UUID.randomUUID()));

        assertThatThrownBy(() -> offers.saveAndFlush(offer(UUID.randomUUID())))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("offers_one_pending_per_trip");
    }

    @Test
    void aDriverIsNeverOfferedTheSameTripTwice() {
        UUID driver = UUID.randomUUID();
        Offer first = offers.saveAndFlush(offer(driver));
        first.decline(Instant.now());
        offers.saveAndFlush(first);

        assertThatThrownBy(() -> offers.saveAndFlush(offer(driver)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("offers_trip_driver_key");
    }

    private Offer offer(UUID driver) {
        Instant now = Instant.now();
        return Offer.open(UUID.randomUUID(), job.tripId(), driver, 800, now, now.plusSeconds(15));
    }
}
