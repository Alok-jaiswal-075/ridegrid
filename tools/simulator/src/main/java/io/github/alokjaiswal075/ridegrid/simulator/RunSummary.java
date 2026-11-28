package io.github.alokjaiswal075.ridegrid.simulator;

import io.github.alokjaiswal075.ridegrid.simulator.TripLog.Outcome;
import io.github.alokjaiswal075.ridegrid.simulator.TripLog.Trip;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToIntFunction;

/**
 * The numbers a run reports, worked out from the trips the riders recorded.
 *
 * @param trips         every trip requested
 * @param outcomes      how many trips ended each way
 * @param assigned      trips that got a driver
 * @param assignable    trips that could have got one: all of them, minus those the rider cancelled before a driver
 *                      came (the rider's choice, not a matching failure)
 * @param timeToAssign  p50, p95, p99 and max of the assigned trips' time to assign, or empty when none was assigned
 * @param offersPerTrip offers sent per trip, on average
 * @param maxOffers     the most offers any one trip needed
 */
public record RunSummary(int trips, Map<Outcome, Integer> outcomes, int assigned, int assignable,
                         List<Duration> timeToAssign, double offersPerTrip, int maxOffers) {

    /** The percentiles reported, in the order of {@link #timeToAssign()} (max is the 100th) */
    static final double[] PERCENTILES = {50, 95, 99, 100};

    /** @param offersFor how many offers drivers received for a trip id */
    public static RunSummary of(List<Trip> trips, ToIntFunction<String> offersFor) {
        Map<Outcome, Integer> outcomes = new EnumMap<>(Outcome.class);
        for (Outcome outcome : Outcome.values()) {
            outcomes.put(outcome, 0);
        }
        List<Duration> waits = new ArrayList<>();
        int cancelledBeforeADriver = 0;
        int offers = 0;
        int maxOffers = 0;
        for (Trip trip : trips) {
            outcomes.merge(trip.outcome(), 1, Integer::sum);
            if (trip.timeToAssign() != null) {
                waits.add(trip.timeToAssign());
            } else if (trip.outcome() == Outcome.RIDER_CANCELLED) {
                cancelledBeforeADriver++;
            }
            int tripOffers = offersFor.applyAsInt(trip.tripId());
            offers += tripOffers;
            maxOffers = Math.max(maxOffers, tripOffers);
        }
        waits.sort(Comparator.naturalOrder());
        List<Duration> percentiles = new ArrayList<>();
        if (!waits.isEmpty()) {
            for (double p : PERCENTILES) {
                percentiles.add(percentile(waits, p));
            }
        }
        double perTrip = trips.isEmpty() ? 0 : (double) offers / trips.size();
        return new RunSummary(trips.size(), outcomes, waits.size(), trips.size() - cancelledBeforeADriver,
                List.copyOf(percentiles), perTrip, maxOffers);
    }

    /**
     * The nearest-rank percentile of sorted values: the smallest value with at least {@code p}% of all values at or
     * below it. No interpolation, so it is always a time some rider actually waited.
     */
    static Duration percentile(List<Duration> sorted, double p) {
        Objects.checkIndex(0, sorted.size());
        int rank = (int) Math.ceil(p / 100 * sorted.size());
        return sorted.get(Math.max(rank, 1) - 1);
    }

    /** The share of assignable trips that got a driver, from 0 to 1 */
    public double assignedShare() {
        return assignable == 0 ? 0 : (double) assigned / assignable;
    }

    /** The summary table, one line per row */
    public List<String> lines() {
        List<String> lines = new ArrayList<>();
        lines.add(row("Trips requested", trips));
        lines.add(row("  completed", outcomes.get(Outcome.COMPLETED)));
        lines.add(row("  cancelled by the rider", outcomes.get(Outcome.RIDER_CANCELLED)));
        lines.add(row("  cancelled otherwise", outcomes.get(Outcome.CANCELLED)));
        lines.add(row("  unfulfilled (no driver)", outcomes.get(Outcome.UNFULFILLED)));
        lines.add(row("  unfinished at the end", outcomes.get(Outcome.UNFINISHED)));
        lines.add(row("Assigned a driver", "%d of %d (%s)".formatted(assigned, assignable,
                percent(assignedShare()))));
        String[] names = {"p50", "p95", "p99", "max"};
        for (int i = 0; i < timeToAssign.size(); i++) {
            lines.add(row(i == 0 ? "Time to assign, " + names[i] : "                " + names[i],
                    seconds(timeToAssign.get(i))));
        }
        lines.add(row("Offers per trip", "%.2f on average, at most %d".formatted(offersPerTrip, maxOffers)));
        return lines;
    }

    private static String row(String label, Object value) {
        return "  %-28s %s".formatted(label, value);
    }

    static String seconds(Duration duration) {
        return String.format(Locale.ROOT, "%.2f s", duration.toNanos() / 1e9);
    }

    static String percent(double share) {
        return String.format(Locale.ROOT, "%.1f %%", share * 100);
    }
}
