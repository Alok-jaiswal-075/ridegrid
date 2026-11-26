package io.github.alokjaiswal075.ridegrid.trip.domain;

import java.util.UUID;

/** A move the trip's current status doesn't allow, such as completing a trip that never started. */
public class IllegalTransitionException extends RuntimeException {

    private final UUID tripId;
    private final TripStatus from;
    private final String action;

    public IllegalTransitionException(UUID tripId, TripStatus from, String action) {
        super("Trip " + tripId + " can't " + action + " while " + from);
        this.tripId = tripId;
        this.from = from;
        this.action = action;
    }

    public UUID tripId() {
        return tripId;
    }

    public TripStatus from() {
        return from;
    }

    public String action() {
        return action;
    }
}
