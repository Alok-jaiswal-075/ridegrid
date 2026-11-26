package io.github.alokjaiswal075.ridegrid.trip.domain;

import java.util.UUID;

/** Someone who isn't this trip's driver (or rider) tried to move it. */
public class NotTripParticipantException extends RuntimeException {

    public NotTripParticipantException(UUID tripId, UUID who) {
        super("User " + who + " is not part of trip " + tripId);
    }
}
