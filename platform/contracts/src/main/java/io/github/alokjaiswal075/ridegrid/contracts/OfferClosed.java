package io.github.alokjaiswal075.ridegrid.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Objects;
import java.util.UUID;

/**
 * Payload of {@code dispatch.offer-expired} and {@code dispatch.offer-cancelled}: the offer can no longer be accepted.
 *
 * @param reason a short machine-readable reason, for example EXPIRED or TRIP_CANCELLED
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OfferClosed(UUID offerId, UUID tripId, UUID driverId, String reason) implements EventPayload {

    public OfferClosed {
        Objects.requireNonNull(offerId, "offerId");
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(driverId, "driverId");
        Objects.requireNonNull(reason, "reason");
    }
}
