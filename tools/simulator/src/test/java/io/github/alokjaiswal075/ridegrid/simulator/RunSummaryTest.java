package io.github.alokjaiswal075.ridegrid.simulator;

import io.github.alokjaiswal075.ridegrid.simulator.TripLog.Outcome;
import io.github.alokjaiswal075.ridegrid.simulator.TripLog.Trip;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The run's numbers: what counts as assigned, which wait is the p95, and offers per trip. */
class RunSummaryTest {

    private static final Instant T0 = Instant.parse("2026-11-28T10:00:00Z");

    @Test
    void percentilesAreWaitsSomeRiderActuallyHad() {
        // 1 s, 2 s, ... 20 s
        List<Duration> waits = IntStream.rangeClosed(1, 20).mapToObj(Duration::ofSeconds).toList();

        assertThat(RunSummary.percentile(waits, 50)).isEqualTo(Duration.ofSeconds(10));
        assertThat(RunSummary.percentile(waits, 95)).isEqualTo(Duration.ofSeconds(19));
        assertThat(RunSummary.percentile(waits, 99)).isEqualTo(Duration.ofSeconds(20));
        assertThat(RunSummary.percentile(waits, 100)).isEqualTo(Duration.ofSeconds(20));
        assertThat(RunSummary.percentile(List.of(Duration.ofMillis(700)), 50)).isEqualTo(Duration.ofMillis(700));
    }

    @Test
    void aTripTheRiderCancelledBeforeADriverCameIsNotAMatchingFailure() {
        List<Trip> trips = List.of(
                trip("a", Duration.ofMillis(1_500), Outcome.COMPLETED),
                trip("b", Duration.ofMillis(900), Outcome.COMPLETED),
                // Cancelled by the rider after a driver was assigned: still assigned
                trip("c", Duration.ofMillis(2_000), Outcome.RIDER_CANCELLED),
                // Cancelled before any driver: left out of the share
                trip("d", null, Outcome.RIDER_CANCELLED),
                trip("e", null, Outcome.UNFULFILLED));

        RunSummary summary = RunSummary.of(trips, id -> 1);

        assertThat(summary.trips()).isEqualTo(5);
        assertThat(summary.assigned()).isEqualTo(3);
        assertThat(summary.assignable()).isEqualTo(4);
        assertThat(summary.assignedShare()).isEqualTo(0.75);
        assertThat(summary.outcomes()).containsEntry(Outcome.COMPLETED, 2).containsEntry(Outcome.RIDER_CANCELLED, 2)
                .containsEntry(Outcome.UNFULFILLED, 1).containsEntry(Outcome.CANCELLED, 0);
        assertThat(summary.timeToAssign()).containsExactly(Duration.ofMillis(1_500), Duration.ofMillis(2_000),
                Duration.ofMillis(2_000), Duration.ofMillis(2_000));
    }

    @Test
    void offersAreCountedPerTrip() {
        List<Trip> trips = List.of(trip("a", Duration.ofSeconds(1), Outcome.COMPLETED),
                trip("b", Duration.ofSeconds(9), Outcome.COMPLETED), trip("c", null, Outcome.UNFULFILLED));
        Map<String, Integer> offers = Map.of("a", 1, "b", 3, "c", 5);

        RunSummary summary = RunSummary.of(trips, offers::get);

        assertThat(summary.offersPerTrip()).isEqualTo(3.0);
        assertThat(summary.maxOffers()).isEqualTo(5);
    }

    @Test
    void aRunWithoutTripsStillReports() {
        RunSummary summary = RunSummary.of(new ArrayList<>(), id -> 0);

        assertThat(summary.timeToAssign()).isEmpty();
        assertThat(summary.assignedShare()).isZero();
        assertThat(summary.lines()).anyMatch(line -> line.contains("Trips requested") && line.endsWith(" 0"));
    }

    @Test
    void theTableShowsSecondsAndPercentages() {
        RunSummary summary = RunSummary.of(List.of(trip("a", Duration.ofMillis(1_234), Outcome.COMPLETED)), id -> 1);

        assertThat(summary.lines())
                .anyMatch(line -> line.contains("Assigned a driver") && line.endsWith("1 of 1 (100.0 %)"))
                .anyMatch(line -> line.contains("Time to assign, p50") && line.endsWith("1.23 s"))
                .anyMatch(line -> line.contains("Offers per trip") && line.endsWith("1.00 on average, at most 1"));
    }

    private static Trip trip(String id, Duration waited, Outcome outcome) {
        return new Trip(id, 1, T0, waited, false, outcome);
    }
}
