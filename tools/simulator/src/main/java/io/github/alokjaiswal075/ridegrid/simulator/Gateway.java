package io.github.alokjaiswal075.ridegrid.simulator;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * JSON over HTTP to the gateway, the way a rider's or driver's app would call it.
 *
 * <p>A 429 (rate limited) is waited out and sent again, so the simulator slows down to what the gateway allows
 * instead of failing. Login allows one request per second per address, so signing in many users takes a while.
 * Every 429 is counted for the report.
 */
public class Gateway {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration FIRST_BACKOFF = Duration.ofMillis(250);
    private static final Duration MAX_BACKOFF = Duration.ofSeconds(2);
    private static final int MAX_ATTEMPTS = 60;

    private final URI baseUrl;
    private final JsonMapper json;
    private final HttpClient http;
    private final AtomicLong rateLimited = new AtomicLong();

    public Gateway(URI baseUrl, JsonMapper json) {
        this.baseUrl = baseUrl;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    /**
     * What came back: the status and the JSON body, which is a missing node when there was none.
     *
     * @param status the HTTP status
     * @param body   the parsed body
     */
    public record Reply(int status, JsonNode body) {

        public boolean ok() {
            return status >= 200 && status < 300;
        }

        /** The {@code code} of a Problem Details error, or "" */
        public String code() {
            return body.path("code").asString("");
        }
    }

    public Reply get(String path, String token) throws InterruptedException {
        return send(request(path, token).GET());
    }

    public Reply post(String path, String token, Object body) throws InterruptedException {
        return post(path, token, body, Map.of());
    }

    /** A POST with extra headers, such as the {@code Idempotency-Key} of a trip request. */
    public Reply post(String path, String token, Object body, Map<String, String> headers)
            throws InterruptedException {
        HttpRequest.Builder request = request(path, token).POST(jsonBody(body));
        headers.forEach(request::header);
        return send(request);
    }

    public Reply put(String path, String token, Object body) throws InterruptedException {
        return send(request(path, token).PUT(jsonBody(body)));
    }

    /**
     * Opens a Server-Sent Events stream. The caller reads its lines and closes the stream when done; it has no
     * timeout, because a stream stays open for as long as the user is online.
     */
    public HttpResponse<Stream<String>> stream(String path, String token) throws InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(baseUrl.resolve(path))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "text/event-stream")
                .GET()
                .build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofLines());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not open " + path, e);
        }
    }

    /** How many requests the gateway rate-limited, retries included */
    public long rateLimited() {
        return rateLimited.get();
    }

    private HttpRequest.Builder request(String path, String token) {
        HttpRequest.Builder request = HttpRequest.newBuilder(baseUrl.resolve(path)).timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json");
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request;
    }

    private HttpRequest.BodyPublisher jsonBody(Object body) {
        return HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
    }

    private Reply send(HttpRequest.Builder builder) throws InterruptedException {
        HttpRequest request = builder.header("Content-Type", "application/json").build();
        Duration backoff = FIRST_BACKOFF;
        for (int attempt = 1; ; attempt++) {
            HttpResponse<String> response;
            try {
                response = http.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (IOException e) {
                throw new UncheckedIOException(request.method() + " " + request.uri().getPath() + " failed", e);
            }
            if (response.statusCode() != 429 || attempt == MAX_ATTEMPTS) {
                return new Reply(response.statusCode(), parse(response.body()));
            }
            rateLimited.incrementAndGet();
            Thread.sleep(backoff);
            backoff = backoff.multipliedBy(2).compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : backoff.multipliedBy(2);
        }
    }

    private JsonNode parse(String body) {
        return body == null || body.isBlank() ? MissingNode.getInstance() : json.readTree(body);
    }
}
