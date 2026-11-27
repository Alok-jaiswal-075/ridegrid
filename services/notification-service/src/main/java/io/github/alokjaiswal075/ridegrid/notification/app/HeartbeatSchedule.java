package io.github.alokjaiswal075.ridegrid.notification.app;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class HeartbeatSchedule {

    private final SseHub hub;

    public HeartbeatSchedule(SseHub hub) {
        this.hub = hub;
    }

    @Scheduled(fixedDelayString = "${ridegrid.notification.heartbeat-interval:15s}")
    public void beat() {
        hub.heartbeat();
    }
}
