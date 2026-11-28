package io.github.alokjaiswal075.ridegrid.simulator;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Lines as notification-service writes them, and the corners of the format a client must handle. */
class SseParserTest {

    @Test
    void anEventEndsAtTheBlankLine() {
        List<SseParser.Event> events = parse(
                ":connected",
                "",
                "id:4a7c",
                "event:offer.created",
                "data:{\"offerId\":\"o-1\"}",
                "",
                ":ping",
                "");

        assertThat(events).containsExactly(new SseParser.Event("4a7c", "offer.created", "{\"offerId\":\"o-1\"}"));
    }

    @Test
    void oneSpaceAfterTheColonIsDroppedAndDataLinesAreJoined() {
        List<SseParser.Event> events = parse("event: trip.updated", "data: {\"a\":1,", "data:  \"b\":2}", "");

        assertThat(events).containsExactly(new SseParser.Event(null, "trip.updated", "{\"a\":1,\n \"b\":2}"));
    }

    @Test
    void anEventWithoutANameIsAMessageAndFieldsDoNotLeakIntoTheNext() {
        List<SseParser.Event> events = parse("id:1", "event:offer.closed", "data:x", "", "data:y", "");

        assertThat(events).containsExactly(
                new SseParser.Event("1", "offer.closed", "x"),
                new SseParser.Event(null, "message", "y"));
    }

    @Test
    void aBlockWithoutDataIsNotAnEvent() {
        assertThat(parse("event:offer.created", "", "retry:3000", "")).isEmpty();
    }

    private static List<SseParser.Event> parse(String... lines) {
        SseParser parser = new SseParser();
        List<SseParser.Event> events = new ArrayList<>();
        for (String line : lines) {
            parser.accept(line).ifPresent(events::add);
        }
        return events;
    }
}
