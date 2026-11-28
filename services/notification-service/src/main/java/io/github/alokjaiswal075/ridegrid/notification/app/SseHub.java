package io.github.alokjaiswal075.ridegrid.notification.app;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The open SSE streams of this instance, by user. A user may have several (two tabs, a phone and a laptop), and each
 * gets every event for that user.
 *
 * <p>A stream is forgotten when it completes, errors or times out, and also when a write to it fails, which is
 * usually how a vanished client shows itself (the heartbeat makes sure that happens even on a quiet stream).
 *
 * <p>On shutdown every stream is completed first, before the web server's graceful shutdown: an open stream counts
 * as a request in progress, and the server would otherwise wait out its whole shutdown timeout. Clients (a browser
 * EventSource reconnects by itself) then reconnect to another instance.
 */
@Component
public class SseHub implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(SseHub.class);

    private final Map<UUID, Set<SseEmitter>> streams = new ConcurrentHashMap<>();
    private volatile boolean running;

    public SseHub(MeterRegistry meters) {
        Gauge.builder("ridegrid.sse.connections", this, SseHub::connections)
                .description("SSE streams open on this instance")
                .register(meters);
    }

    /** A new stream for the user, with no server-side timeout: it stays open until the client leaves. */
    public SseEmitter connect(UUID userId) {
        SseEmitter emitter = new SseEmitter(0L);
        streams.computeIfAbsent(userId, id -> ConcurrentHashMap.newKeySet()).add(emitter);
        emitter.onCompletion(() -> forget(userId, emitter));
        emitter.onTimeout(() -> forget(userId, emitter));
        emitter.onError(error -> forget(userId, emitter));
        // A first line straight away, so the client (and any proxy) sees the stream is open
        write(userId, emitter, SseEmitter.event().comment("connected"));
        return emitter;
    }

    /**
     * Sends one event to every stream the user has open on this instance.
     *
     * @param id the source event's id, so a client can drop a repeat (delivery is at-least-once)
     * @return how many streams it reached
     */
    public int send(UUID userId, String eventName, String id, Object data) {
        Set<SseEmitter> userStreams = streams.get(userId);
        if (userStreams == null) {
            return 0;
        }
        int reached = 0;
        for (SseEmitter emitter : userStreams) {
            SseEmitter.SseEventBuilder event = SseEmitter.event().id(id).name(eventName)
                    .data(data, MediaType.APPLICATION_JSON);
            if (write(userId, emitter, event)) {
                reached++;
            }
        }
        return reached;
    }

    /** A comment on every open stream. Clients ignore comments; a failed write tells us the client is gone. */
    public void heartbeat() {
        streams.forEach((userId, userStreams) ->
                userStreams.forEach(emitter -> write(userId, emitter, SseEmitter.event().comment("ping"))));
    }

    public int connections() {
        return streams.values().stream().mapToInt(Set::size).sum();
    }

    private boolean write(UUID userId, SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
            return true;
        } catch (IOException | IllegalStateException e) {
            // Spring MVC has already ended the request after a failed write; just stop writing to it
            log.debug("Dropping a stream of user {}: {}", userId, e.getMessage());
            forget(userId, emitter);
            return false;
        }
    }

    private void forget(UUID userId, SseEmitter emitter) {
        streams.computeIfPresent(userId, (id, userStreams) -> {
            userStreams.remove(emitter);
            return userStreams.isEmpty() ? null : userStreams;
        });
    }

    @Override
    public void start() {
        running = true;
    }

    /** Ends every open stream, so shutdown doesn't wait on them. */
    @Override
    public void stop() {
        running = false;
        streams.values().forEach(userStreams -> userStreams.forEach(SseEmitter::complete));
        streams.clear();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** The highest phase stops first: before the web server's graceful shutdown waits on open requests. */
    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }
}
