package io.github.alokjaiswal075.ridegrid.simulator;

import io.github.alokjaiswal075.ridegrid.simulator.TripLog.Outcome;
import io.github.alokjaiswal075.ridegrid.simulator.TripLog.Trip;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TripCsvTest {

    @Test
    void oneLinePerTripInRequestOrderUnderAHeader(@TempDir Path dir) throws Exception {
        Instant t0 = Instant.parse("2026-11-28T10:00:00Z");
        List<Trip> trips = List.of(
                new Trip("t-2", 4, t0.plusSeconds(30), null, false, Outcome.UNFULFILLED),
                new Trip("t-1", 3, t0, Duration.ofMillis(1_840), true, Outcome.COMPLETED));

        Path file = TripCsv.write(dir.resolve("out"), t0, trips, id -> id.equals("t-1") ? 2 : 5);

        assertThat(file.getFileName()).hasToString("run-20261128-100000.csv");
        assertThat(Files.readAllLines(file)).containsExactly(
                TripCsv.HEADER,
                "t-1,3,2026-11-28T10:00:00Z,COMPLETED,1840,true,2",
                "t-2,4,2026-11-28T10:00:30Z,UNFULFILLED,,false,5");
    }
}
