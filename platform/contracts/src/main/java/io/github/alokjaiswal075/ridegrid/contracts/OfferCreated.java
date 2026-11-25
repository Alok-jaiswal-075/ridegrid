package io.github.alokjaiswal075.ridegrid.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Payload of {@code dispatch.offer-created}: one driver has been held and offered one trip until {@code expiresAt}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OfferCreated(
        UUID offerId,
        UUID tripId,
        UUID driverId,
        UUID riderId,
        GeoPoint pickup,
        GeoPoint dropoff,
        Money fare,
        int distanceMeters,
        Instant expiresAt) implements EventPayload {

    public OfferCreated {
        Objects.requireNonNull(offerId, "offerId");
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(driverId, "driverId");
        Objects.requireNonNull(riderId, "riderId");
        Objects.requireNonNull(pickup, "pickup");
        Objects.requireNonNull(dropoff, "dropoff");
        Objects.requireNonNull(fare, "fare");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }
}
