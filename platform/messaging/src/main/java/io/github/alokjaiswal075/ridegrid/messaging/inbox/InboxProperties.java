package io.github.alokjaiswal075.ridegrid.messaging.inbox;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code ridegrid.inbox.*}: how long processed event ids are remembered.
 *
 * @param retention       keep ids at least this long; must be longer than the topics' retention (Kafka's default is
 *                        7 days), or an old event replayed from Kafka would be applied again
 * @param cleanupInterval how often old ids are deleted
 * @param cleanupEnabled  run the background cleanup
 */
@ConfigurationProperties("ridegrid.inbox")
public record InboxProperties(
        @DefaultValue("14d") Duration retention,
        @DefaultValue("1h") Duration cleanupInterval,
        @DefaultValue("true") boolean cleanupEnabled) {
}
