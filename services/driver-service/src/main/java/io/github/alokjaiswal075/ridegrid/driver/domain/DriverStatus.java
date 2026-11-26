package io.github.alokjaiswal075.ridegrid.driver.domain;

/** Where a driver is in their shift. Only AVAILABLE drivers can be offered a trip. */
public enum DriverStatus {
    OFFLINE,
    AVAILABLE,
    /** Reserved for one offer while the driver decides; nobody else can offer them a trip meanwhile. */
    HELD,
    ON_TRIP
}
