package io.github.alokjaiswal075.ridegrid.contracts;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Every event type RideGrid publishes, and the payload record each one carries.
 * Names follow {@code <aggregate>.<past-tense-kebab>}.
 */
public final class EventTypes {

    /** The envelope version written by today's producers. Bump it for a breaking payload change. */
    public static final int CURRENT_VERSION = 1;

    public static final String TRIP_REQUESTED = "trip.requested";
    public static final String TRIP_DRIVER_ASSIGNED = "trip.driver-assigned";
    public static final String TRIP_DRIVER_ARRIVED = "trip.driver-arrived";
    public static final String TRIP_STARTED = "trip.started";
    public static final String TRIP_COMPLETED = "trip.completed";
    public static final String TRIP_CANCELLED = "trip.cancelled";
    public static final String TRIP_UNFULFILLED = "trip.unfulfilled";

    public static final String DISPATCH_OFFER_CREATED = "dispatch.offer-created";
    public static final String DISPATCH_OFFER_EXPIRED = "dispatch.offer-expired";
    public static final String DISPATCH_OFFER_CANCELLED = "dispatch.offer-cancelled";
    public static final String DISPATCH_DRIVER_ASSIGNED = "dispatch.driver-assigned";
    public static final String DISPATCH_FAILED = "dispatch.failed";

    private static final Map<String, Class<? extends EventPayload>> PAYLOAD_TYPES = Map.ofEntries(
            Map.entry(TRIP_REQUESTED, TripSnapshot.class),
            Map.entry(TRIP_DRIVER_ASSIGNED, TripSnapshot.class),
            Map.entry(TRIP_DRIVER_ARRIVED, TripSnapshot.class),
            Map.entry(TRIP_STARTED, TripSnapshot.class),
            Map.entry(TRIP_COMPLETED, TripSnapshot.class),
            Map.entry(TRIP_CANCELLED, TripSnapshot.class),
            Map.entry(TRIP_UNFULFILLED, TripSnapshot.class),
            Map.entry(DISPATCH_OFFER_CREATED, OfferCreated.class),
            Map.entry(DISPATCH_OFFER_EXPIRED, OfferClosed.class),
            Map.entry(DISPATCH_OFFER_CANCELLED, OfferClosed.class),
            Map.entry(DISPATCH_DRIVER_ASSIGNED, DriverAssigned.class),
            Map.entry(DISPATCH_FAILED, DispatchFailed.class));

    private EventTypes() {
    }

    /**
     * The payload record for an event type, or empty for a type this build doesn't know.
     * Consumers skip unknown types instead of failing, so a producer can add a type before its consumers learn it.
     */
    public static Optional<Class<? extends EventPayload>> payloadType(String eventType) {
        return Optional.ofNullable(PAYLOAD_TYPES.get(eventType));
    }

    public static Set<String> all() {
        return PAYLOAD_TYPES.keySet();
    }
}
