package io.github.alokjaiswal075.ridegrid.dispatch;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.dispatch.app.DispatchJobs;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.JobStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** One dispatch job per requested trip, however many times the event arrives. */
class JobStartIT extends DispatchIntegrationTest {

    @Autowired
    DispatchJobs dispatchJobs;

    @Autowired
    DispatchJobRepository jobs;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    EventCodec codec;

    @Autowired
    FakeDriverClient drivers;

    /** No drivers anywhere, so the job's first round finds nobody and the job stays SEARCHING. */
    @BeforeEach
    void noDrivers() {
        drivers.reset();
    }

    @Test
    void aRequestedTripOnKafkaStartsASearchForItsDriver() {
        EventEnvelope<TripSnapshot> requested = requested(UUID.randomUUID());

        kafka.send(Topics.TRIP_EVENTS, requested.aggregateId(), codec.encode(requested));

        UUID tripId = requested.payload().tripId();
        await().atMost(Duration.ofSeconds(20)).until(() -> jobs.existsById(tripId));
        DispatchJob job = jobs.findById(tripId).orElseThrow();
        assertThat(job.status()).isEqualTo(JobStatus.SEARCHING);
        assertThat(job.riderId()).isEqualTo(requested.payload().riderId());
        assertThat(job.dropoff()).isEqualTo(requested.payload().dropoff());
        assertThat(job.fare()).isEqualTo(Money.inr(14_100));
    }

    @Test
    void aRepeatedOrReplayedEventMakesOneJob() {
        UUID tripId = UUID.randomUUID();
        EventEnvelope<TripSnapshot> requested = requested(tripId);

        assertThat(dispatchJobs.start(requested)).isTrue();
        assertThat(dispatchJobs.start(requested)).as("the same event again").isFalse();
        assertThat(dispatchJobs.start(requested(tripId))).as("another event for the same trip").isFalse();

        assertThat(jobs.findAllById(List.of(tripId))).hasSize(1);
    }

    static EventEnvelope<TripSnapshot> requested(UUID tripId) {
        TripSnapshot trip = new TripSnapshot(tripId, UUID.randomUUID(), null, "REQUESTED",
                new GeoPoint(12.9756, 77.6050), new GeoPoint(12.9352, 77.6245), Money.inr(14_100),
                new BigDecimal("1.00"), null, null, null);
        return EventEnvelope.create(EventTypes.TRIP_REQUESTED, tripId.toString(), trip, Instant.now());
    }
}
