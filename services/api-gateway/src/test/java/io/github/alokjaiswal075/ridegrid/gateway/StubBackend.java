package io.github.alokjaiswal075.ridegrid.gateway;

import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A stand-in for one service: answers every request with what it received, as JSON, and remembers the last request.
 * Like a real service, it echoes the X-Request-Id it was given.
 */
final class StubBackend implements AutoCloseable {

    /** What the stub saw. Header names are lower-cased. */
    record Received(String method, String path, String query, Map<String, String> headers, String body) {
    }

    private final String name;
    private final HttpServer server;
    private final AtomicReference<Received> last = new AtomicReference<>();

    private StubBackend(String name) {
        this.name = name;
        try {
            this.server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", exchange -> {
            Map<String, String> headers = new TreeMap<>();
            exchange.getRequestHeaders().forEach((key, values) -> headers.put(key.toLowerCase(), values.getFirst()));
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Received received = new Received(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    exchange.getRequestURI().getRawQuery(), headers, body);
            last.set(received);

            Map<String, Object> answer = new LinkedHashMap<>();
            answer.put("service", name);
            answer.put("method", received.method());
            answer.put("path", received.path());
            answer.put("query", received.query());
            answer.put("body", received.body());
            byte[] bytes = JsonMapper.shared().writeValueAsBytes(answer);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            if (headers.containsKey("x-request-id")) {
                exchange.getResponseHeaders().add("X-Request-Id", headers.get("x-request-id"));
            }
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    static StubBackend start(String name) {
        return new StubBackend(name);
    }

    String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    Received lastRequest() {
        return last.get();
    }

    void forget() {
        last.set(null);
    }

    @Override
    public void close() {
        server.stop(0);
    }

    @Override
    public String toString() {
        return name;
    }
}
