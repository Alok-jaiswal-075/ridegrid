package io.github.alokjaiswal075.ridegrid.simulator;

import io.github.alokjaiswal075.ridegrid.simulator.TripLog.Trip;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToIntFunction;

/** Writes one line per trip, for a spreadsheet or a second look at a run. */
public final class TripCsv {

    static final String HEADER = "trip_id,rider,requested_at,outcome,time_to_assign_ms,seen_by_poll,offers";
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .withZone(ZoneOffset.UTC);

    private TripCsv() {
    }

    /** Writes {@code run-<UTC time>.csv} into {@code dir}, creating it if needed, and returns the file. */
    public static Path write(Path dir, Instant runStarted, List<Trip> trips, ToIntFunction<String> offersFor) {
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        trips.stream().sorted(Comparator.comparing(Trip::requestedAt))
                .forEach(trip -> lines.add(line(trip, offersFor)));
        try {
            Files.createDirectories(dir);
            return Files.write(dir.resolve("run-" + FILE_TIME.format(runStarted) + ".csv"), lines);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write the trips to " + dir, e);
        }
    }

    static String line(Trip trip, ToIntFunction<String> offersFor) {
        String waited = trip.timeToAssign() == null ? "" : Long.toString(trip.timeToAssign().toMillis());
        return String.join(",", trip.tripId(), Integer.toString(trip.rider()), trip.requestedAt().toString(),
                trip.outcome().name(), waited, Boolean.toString(trip.seenByPoll()),
                Integer.toString(offersFor.applyAsInt(trip.tripId())));
    }
}
