package io.github.alokjaiswal075.ridegrid.simulator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * A user's live updates. It reads their SSE stream on its own virtual thread and hands each event, its data parsed
 * as JSON, to a listener. If the connection drops, it connects again, until it is closed.
 */
public final class EventStream implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(EventStream.class);
    private static final String PATH = "/api/notifications/stream";
    private static final Duration RECONNECT_DELAY = Duration.ofSeconds(1);

    /**
     * An event as the listener gets it.
     *
     * @param name for example {@code offer.created} or {@code trip.updated}
     * @param data the event's JSON
     */
    public record Event(String name, JsonNode data) {
    }

    private final Gateway gateway;
    private final String owner;
    private final String token;
    private final JsonMapper json;
    private final Consumer<Event> listener;
    private final CountDownLatch connected = new CountDownLatch(1);
    private final Thread reader;
    private volatile boolean open = true;
    private volatile Stream<String> lines;

    private EventStream(Gateway gateway, String owner, String token, JsonMapper json, Consumer<Event> listener) {
        this.gateway = gateway;
        this.owner = owner;
        this.token = token;
        this.json = json;
        this.listener = listener;
        this.reader = Thread.ofVirtual().name("events-" + owner).start(this::read);
    }

    /** Opens the stream for one user. {@code owner} only names the reading thread and the log lines. */
    public static EventStream open(Gateway gateway, String owner, String token, JsonMapper json,
                                   Consumer<Event> listener) {
        return new EventStream(gateway, owner, token, json, listener);
    }

    /** Waits for the stream's {@code :connected} line. From then on, no event for this user is missed. */
    public void awaitConnected(Duration timeout) throws InterruptedException {
        if (!connected.await(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            throw new SimulationException("The event stream for " + owner + " didn't connect within " + timeout);
        }
    }

    @Override
    public void close() {
        open = false;
        Stream<String> current = lines;
        if (current != null) {
            // Closing the body ends the connection, which ends the read below
            current.close();
        }
        reader.interrupt();
    }

    private void read() {
        while (open) {
            try {
                HttpResponse<Stream<String>> response = gateway.stream(PATH, token);
                lines = response.body();
                if (response.statusCode() != 200) {
                    lines.close();
                    log.warn("The event stream for {} answered {}", owner, response.statusCode());
                } else {
                    readEvents(lines);
                }
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                if (open) {
                    log.debug("The event stream for {} dropped: {}", owner, e.toString());
                }
            }
            if (open) {
                try {
                    Thread.sleep(RECONNECT_DELAY);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }

    private void readEvents(Stream<String> body) {
        SseParser parser = new SseParser();
        try (body) {
            body.forEach(line -> {
                if (line.startsWith(":connected")) {
                    connected.countDown();
                }
                parser.accept(line).ifPresent(this::deliver);
            });
        }
    }

    private void deliver(SseParser.Event event) {
        try {
            listener.accept(new Event(event.name(), json.readTree(event.data())));
        } catch (RuntimeException e) {
            log.warn("Skipped an event for {} ({}): {}", owner, event.name(), e.toString());
        }
    }
}
