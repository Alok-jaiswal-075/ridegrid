package io.github.alokjaiswal075.ridegrid.messaging.kafka;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code ridegrid.kafka.*}: how a failing record is retried before it goes to the dead-letter topic.
 * The defaults retry three times, after 500 ms, 1 s and 2 s.
 *
 * @param retries         retries after the first attempt
 * @param retryInterval   the first pause
 * @param retryMultiplier each later pause is this much longer
 */
@ConfigurationProperties("ridegrid.kafka")
public record ConsumerRetryProperties(
        @DefaultValue("3") int retries,
        @DefaultValue("500ms") Duration retryInterval,
        @DefaultValue("2.0") double retryMultiplier) {
}
