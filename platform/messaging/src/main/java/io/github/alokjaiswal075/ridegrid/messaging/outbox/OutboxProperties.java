package io.github.alokjaiswal075.ridegrid.messaging.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code ridegrid.outbox.*}: how often and how much the outbox publisher sends, and how long sent rows are kept.
 *
 * @param publishEnabled  run the background publisher; tests turn it off to call {@code publishBatch()} themselves
 * @param pollInterval    pause between rounds when the outbox is empty or a round failed
 * @param batchSize       rows per round; a full round is followed immediately by the next one
 * @param sendTimeout     how long to wait for Kafka to acknowledge one record
 * @param retention       how long published rows are kept, for debugging, before cleanup deletes them
 * @param cleanupInterval how often cleanup runs
 */
@ConfigurationProperties("ridegrid.outbox")
public record OutboxProperties(
        @DefaultValue("true") boolean publishEnabled,
        @DefaultValue("200ms") Duration pollInterval,
        @DefaultValue("100") int batchSize,
        @DefaultValue("5s") Duration sendTimeout,
        @DefaultValue("7d") Duration retention,
        @DefaultValue("1h") Duration cleanupInterval) {
}
