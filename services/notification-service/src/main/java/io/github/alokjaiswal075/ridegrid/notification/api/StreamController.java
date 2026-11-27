package io.github.alokjaiswal075.ridegrid.notification.api;

import io.github.alokjaiswal075.ridegrid.notification.app.SseHub;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/notifications")
public class StreamController {

    private final SseHub hub;

    public StreamController(SseHub hub) {
        this.hub = hub;
    }

    /**
     * The caller's live updates, for any signed-in role. The token can come as a header or, for a browser
     * EventSource, as {@code ?access_token=}.
     */
    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(Caller caller) {
        return hub.connect(caller.userId());
    }
}
