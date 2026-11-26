package io.github.alokjaiswal075.ridegrid.trip.domain;

/** Who ended a trip early. SYSTEM is the stale-trip sweep. */
public enum CancelledBy {
    RIDER,
    DRIVER,
    SYSTEM
}
