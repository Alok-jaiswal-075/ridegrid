package io.github.alokjaiswal075.ridegrid.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Objects;
import java.util.UUID;

/**
 * Payload of {@code dispatch.failed}: dispatch gave up after its attempt or time limit.
 *
 * @param reason for example MAX_ATTEMPTS or MAX_SEARCH_TIME
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DispatchFailed(UUID tripId, UUID riderId, String reason) implements EventPayload {

    public DispatchFailed {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(riderId, "riderId");
        Objects.requireNonNull(reason, "reason");
    }
}
