package io.github.alokjaiswal075.ridegrid.contracts;

import java.util.Objects;

/**
 * What a rider is told about the assigned driver, snapshotted at assignment time.
 *
 * @param name    the driver's display name
 * @param vehicle a one-line summary, for example "White Maruti Dzire · KA01AB1234"
 */
public record DriverInfo(String name, String vehicle) {

    public DriverInfo {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(vehicle, "vehicle");
    }
}
