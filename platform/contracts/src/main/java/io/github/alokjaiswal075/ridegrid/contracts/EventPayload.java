package io.github.alokjaiswal075.ridegrid.contracts;

/**
 * The body of an {@link EventEnvelope}. Sealed, so a {@code switch} over payloads is checked by the compiler.
 * Every RideGrid event today is about one trip, and its tripId is the Kafka key.
 */
public sealed interface EventPayload
        permits TripSnapshot, OfferCreated, OfferClosed, DriverAssigned, DispatchFailed {
}
