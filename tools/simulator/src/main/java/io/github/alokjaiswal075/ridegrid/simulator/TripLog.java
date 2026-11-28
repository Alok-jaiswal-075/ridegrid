package io.github.alokjaiswal075.ridegrid.simulator;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.LongAdder;

/** Every trip the riders requested, as they saw it. All riders write to it, so it is thread-safe. */
public final class TripLog {

    /** How a trip ended, from the rider's side. */
    public enum Outcome {
        COMPLETED,
        /** The rider cancelled while waiting for a driver, as the cancel rate asks */
        RIDER_CANCELLED,
        /** Cancelled by the driver or by trip-service's sweep */
        CANCELLED,
        /** dispatch found no driver in time */
        UNFULFILLED,
        /** Still running when the run ended */
        UNFINISHED
    }

    /**
     * One finished trip.
     *
     * @param tripId       the trip's id
     * @param rider        the rider's number
     * @param requestedAt  when the rider sent the request
     * @param timeToAssign from sending the request to seeing the driver assigned, or null if no driver was
     * @param seenByPoll   true when the assignment was read from the trip (its timestamps) because the live update
     *                     didn't arrive; false when the rider's stream showed it
     * @param outcome      how it ended
     */
    public record Trip(String tripId, int rider, Instant requestedAt, Duration timeToAssign, boolean seenByPoll,
                       Outcome outcome) {
    }

    private final Queue<Trip> finished = new ConcurrentLinkedQueue<>();
    private final LongAdder requested = new LongAdder();
    private final LongAdder assigned = new LongAdder();

    void requested() {
        requested.increment();
    }

    void assigned() {
        assigned.increment();
    }

    void finished(Trip trip) {
        finished.add(trip);
    }

    public List<Trip> trips() {
        return List.copyOf(finished);
    }

    /** One line for the log while the run goes on */
    public String progress() {
        return "%d trips requested, %d assigned, %d finished".formatted(requested.sum(), assigned.sum(),
                finished.size());
    }

    public String summary() {
        Map<Outcome, Integer> byOutcome = new EnumMap<>(Outcome.class);
        for (Trip trip : finished) {
            byOutcome.merge(trip.outcome(), 1, Integer::sum);
        }
        return "%d trips: %s".formatted(finished.size(), byOutcome);
    }
}
