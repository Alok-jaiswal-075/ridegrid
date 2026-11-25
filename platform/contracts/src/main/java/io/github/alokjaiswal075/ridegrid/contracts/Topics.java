package io.github.alokjaiswal075.ridegrid.contracts;

/**
 * Kafka topic names. One topic per aggregate owner, keyed by tripId, so all events of one trip stay ordered.
 */
public final class Topics {

    /** Owned by trip-service. Consumed by dispatch, driver and notification. */
    public static final String TRIP_EVENTS = "ridegrid.trip.events";

    /** Owned by dispatch-service. Consumed by trip and notification. */
    public static final String DISPATCH_EVENTS = "ridegrid.dispatch.events";

    private static final String DEAD_LETTER_SUFFIX = ".DLT";

    private Topics() {
    }

    /** The topic a consumer's error handler sends a record to once retries are exhausted. */
    public static String deadLetter(String topic) {
        return topic + DEAD_LETTER_SUFFIX;
    }
}
