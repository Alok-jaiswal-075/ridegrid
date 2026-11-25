package io.github.alokjaiswal075.ridegrid.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Objects;
import java.util.UUID;

/**
 * Payload of {@code dispatch.driver-assigned}: a driver accepted the offer and driver-service confirmed the hold.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DriverAssigned(UUID tripId, UUID riderId, UUID offerId, UUID driverId, DriverInfo driver)
        implements EventPayload {

    public DriverAssigned {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(riderId, "riderId");
        Objects.requireNonNull(offerId, "offerId");
        Objects.requireNonNull(driverId, "driverId");
        Objects.requireNonNull(driver, "driver");
    }
}
