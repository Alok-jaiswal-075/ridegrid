package io.github.alokjaiswal075.ridegrid.messaging.inbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Deletes old inbox rows now and then, so {@code processed_events} doesn't grow forever.
 * Every instance may run it: the delete is idempotent, so running it twice costs nothing.
 */
public class InboxCleanup implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(InboxCleanup.class);

    private final InboxHandler inbox;
    private final InboxProperties properties;
    private final Clock clock;
    private ScheduledExecutorService executor;
    private volatile boolean running;

    public InboxCleanup(InboxHandler inbox, InboxProperties properties, Clock clock) {
        this.inbox = inbox;
        this.properties = properties;
        this.clock = clock;
    }

    private void cleanUp() {
        try {
            int deleted = inbox.deleteProcessedBefore(clock.instant().minus(properties.retention()));
            if (deleted > 0) {
                log.info("Deleted {} inbox rows older than {}", deleted, properties.retention());
            }
        } catch (RuntimeException e) {
            log.error("Inbox cleanup failed, retrying on the next tick", e);
        }
    }

    @Override
    public void start() {
        executor = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("inbox-cleanup").daemon().factory());
        long interval = properties.cleanupInterval().toMillis();
        executor.scheduleWithFixedDelay(this::cleanUp, interval, interval, TimeUnit.MILLISECONDS);
        running = true;
    }

    @Override
    public void stop() {
        running = false;
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public boolean isAutoStartup() {
        return properties.cleanupEnabled();
    }
}
