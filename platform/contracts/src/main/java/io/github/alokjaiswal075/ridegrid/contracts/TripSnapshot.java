package io.github.alokjaiswal075.ridegrid.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * The payload of every {@code trip.*} event: the trip as it is right after the change.
 * Consumers take the fields they need, so a new event type never needs a new payload.
 *
 * <p>{@code status} is a string, not an enum, so a consumer built before a new status existed can still read the event.
 *
 * @param driverId     null until a driver is assigned
 * @param driver       null until a driver is assigned
 * @param cancelledBy  RIDER, DRIVER or SYSTEM, only on {@code trip.cancelled}
 * @param cancelReason optional free text, only on {@code trip.cancelled}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record TripSnapshot(
        UUID tripId,
        UUID riderId,
        UUID driverId,
        String status,
        GeoPoint pickup,
        GeoPoint dropoff,
        Money fare,
        BigDecimal surgeMultiplier,
        DriverInfo driver,
        String cancelledBy,
        String cancelReason) implements EventPayload {

    public TripSnapshot {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(riderId, "riderId");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(pickup, "pickup");
        Objects.requireNonNull(dropoff, "dropoff");
        Objects.requireNonNull(fare, "fare");
        Objects.requireNonNull(surgeMultiplier, "surgeMultiplier");
    }
}
