package io.github.alokjaiswal075.ridegrid.driver.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverState;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * A driver's own view: their profile and where they are in their shift.
 *
 * @param profile    null until the driver saves one
 * @param offerId    only while HELD for an offer
 * @param tripId     while HELD or ON_TRIP
 * @param lastSeenAt the last ping, while online
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DriverView(ProfileResponse profile, DriverStatus state, UUID offerId, UUID tripId, Instant lastSeenAt) {

    static DriverView of(ProfileResponse profile, DriverState state, Instant lastSeenAt) {
        return new DriverView(profile, state.status(), state.offerId(), state.tripId(), lastSeenAt);
    }
}
