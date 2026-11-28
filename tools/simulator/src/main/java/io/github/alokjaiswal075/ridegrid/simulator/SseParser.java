package io.github.alokjaiswal075.ridegrid.simulator;

import java.util.Optional;

/**
 * Turns the lines of a Server-Sent Events stream into events: {@code field:value} lines, one optional space after
 * the colon, several {@code data} lines joined with a newline, comment lines starting with a colon, and a blank line
 * ending each event. Feed it one line at a time. (The format's reconnection details, such as {@code retry}, aren't
 * needed here.)
 */
public final class SseParser {

    /**
     * One event.
     *
     * @param id   this event's {@code id} field, or null
     * @param name the {@code event} field, or {@code message} when there is none (as the format says)
     * @param data the {@code data} lines, joined with newlines
     */
    public record Event(String id, String name, String data) {
    }

    private String id;
    private String name;
    private StringBuilder data;

    /** Returns the event that this line ends, if it is the blank line after one. */
    public Optional<Event> accept(String line) {
        if (line.isEmpty()) {
            return dispatch();
        }
        if (line.startsWith(":")) {
            return Optional.empty();
        }
        int colon = line.indexOf(':');
        String field = colon < 0 ? line : line.substring(0, colon);
        String value = colon < 0 ? "" : line.substring(colon + 1);
        if (value.startsWith(" ")) {
            value = value.substring(1);
        }
        switch (field) {
            case "id" -> id = value;
            case "event" -> name = value;
            case "data" -> data = data == null ? new StringBuilder(value) : data.append('\n').append(value);
            default -> {
                // retry and unknown fields don't matter here
            }
        }
        return Optional.empty();
    }

    private Optional<Event> dispatch() {
        Optional<Event> event = data == null ? Optional.empty()
                : Optional.of(new Event(id, name == null ? "message" : name, data.toString()));
        id = null;
        name = null;
        data = null;
        return event;
    }
}
