package io.github.alokjaiswal075.ridegrid.notification;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * A minimal SSE client for tests: reads the stream line by line on a virtual thread and hands back whole events.
 */
final class SseClient implements AutoCloseable {

    /** One event as received; {@code comment} is set for comment lines such as heartbeats. */
    record Event(String id, String name, String data, String comment) {
    }

    private final BlockingQueue<Event> events = new LinkedBlockingQueue<>();
    private final HttpResponse<Stream<String>> response;
    private final Thread reader;

    private SseClient(HttpResponse<Stream<String>> response) {
        this.response = response;
        this.reader = Thread.ofVirtual().start(this::read);
    }

    static SseClient connect(int port, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/notifications/stream?access_token=" + token))
                .header("Accept", "text/event-stream")
                .GET()
                .build();
        HttpResponse<Stream<String>> response = HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofLines());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("Stream refused with " + response.statusCode());
        }
        return new SseClient(response);
    }

    static int statusWithoutToken(int port) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/notifications/stream")).GET().build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /** The next event (comments included), or null if none arrives in time. */
    Event next(Duration within) throws InterruptedException {
        return events.poll(within.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** The next event with this name, skipping comments and other events; null if none arrives in time. */
    Event nextNamed(String name, Duration within) throws InterruptedException {
        long deadline = System.nanoTime() + within.toNanos();
        while (System.nanoTime() < deadline) {
            Event event = events.poll(Math.max(1, (deadline - System.nanoTime()) / 1_000_000), TimeUnit.MILLISECONDS);
            if (event != null && name.equals(event.name())) {
                return event;
            }
        }
        return null;
    }

    private void read() {
        List<String> lines = new ArrayList<>();
        try (Stream<String> body = response.body()) {
            body.forEach(line -> {
                if (!line.isEmpty()) {
                    lines.add(line);
                    return;
                }
                events.add(parse(lines));
                lines.clear();
            });
        } catch (RuntimeException closed) {
            // The test closed the stream
        }
    }

    private static Event parse(List<String> lines) {
        String id = null;
        String name = null;
        String comment = null;
        StringBuilder data = new StringBuilder();
        for (String line : lines) {
            if (line.startsWith(":")) {
                comment = line.substring(1);
            } else if (line.startsWith("id:")) {
                id = line.substring(3);
            } else if (line.startsWith("event:")) {
                name = line.substring(6);
            } else if (line.startsWith("data:")) {
                data.append(line.substring(5));
            }
        }
        return new Event(id, name, data.isEmpty() ? null : data.toString(), comment);
    }

    @Override
    public void close() {
        response.body().close();
        reader.interrupt();
    }
}
