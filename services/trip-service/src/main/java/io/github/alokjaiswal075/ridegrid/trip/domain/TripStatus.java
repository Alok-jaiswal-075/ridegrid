package io.github.alokjaiswal075.ridegrid.trip.domain;

/**
 * Where a trip is in its lifecycle.
 *
 * <pre>
 * REQUESTED -> DRIVER_ASSIGNED -> DRIVER_ARRIVED -> IN_PROGRESS -> COMPLETED
 *     |              |                 |
 *     |              +------ cancel ---+---------------------------> CANCELLED
 *     +-- cancel --------------------------------------------------> CANCELLED
 *     +-- dispatch gave up ----------------------------------------> UNFULFILLED
 * </pre>
 */
public enum TripStatus {
    REQUESTED,
    DRIVER_ASSIGNED,
    DRIVER_ARRIVED,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED,
    UNFULFILLED;

    /** A rider may have at most one active trip (enforced by a partial unique index on exactly these). */
    public boolean isActive() {
        return this == REQUESTED || this == DRIVER_ASSIGNED || this == DRIVER_ARRIVED || this == IN_PROGRESS;
    }

    public boolean isTerminal() {
        return !isActive();
    }
}
