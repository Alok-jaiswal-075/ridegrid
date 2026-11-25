package io.github.alokjaiswal075.ridegrid.messaging;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventPayload;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

/**
 * Turns envelopes into the JSON strings sent to Kafka, and back.
 *
 * <p>It owns its {@link JsonMapper} rather than using the service's, so a service that tunes its HTTP JSON can't
 * change the wire format by accident.
 */
public class EventCodec {

    private final JsonMapper json;

    public EventCodec() {
        this(JsonMapper.builder().build());
    }

    public EventCodec(JsonMapper json) {
        this.json = json;
    }

    public String encode(EventEnvelope<?> envelope) {
        return json.writeValueAsString(envelope);
    }

    /**
     * Reads an envelope in two steps: the {@code eventType} first, then the whole value with that type's payload
     * class. The second step reads straight from the text, so decimals such as a surge of 1.00 keep their scale.
     *
     * @return empty for an event type this build doesn't know; the caller should skip it
     * @throws MalformedEventException if the value isn't a readable envelope
     */
    public Optional<EventEnvelope<? extends EventPayload>> decode(String value) {
        JsonNode tree;
        try {
            tree = json.readTree(value);
        } catch (JacksonException e) {
            throw new MalformedEventException("The record value is not JSON", e);
        }
        JsonNode eventType = tree == null ? null : tree.get("eventType");
        if (eventType == null || !eventType.isString()) {
            throw new MalformedEventException("The record value has no eventType");
        }
        Optional<Class<? extends EventPayload>> payloadClass = EventTypes.payloadType(eventType.asString());
        if (payloadClass.isEmpty()) {
            return Optional.empty();
        }
        JavaType envelopeType = json.getTypeFactory().constructParametricType(EventEnvelope.class, payloadClass.get());
        try {
            return Optional.of(json.readValue(value, envelopeType));
        } catch (JacksonException e) {
            throw new MalformedEventException("Can't read a " + eventType.asString() + " envelope: " + e.getMessage(), e);
        }
    }
}
