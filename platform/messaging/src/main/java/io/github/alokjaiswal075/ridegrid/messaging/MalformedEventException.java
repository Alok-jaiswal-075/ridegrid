package io.github.alokjaiswal075.ridegrid.messaging;

/**
 * A Kafka record that can't be read as a RideGrid event: not JSON, no event type, or a payload that breaks its
 * record's rules. Retrying can't fix it, so the error handler sends it straight to the dead-letter topic.
 */
public class MalformedEventException extends RuntimeException {

    public MalformedEventException(String message) {
        super(message);
    }

    public MalformedEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
