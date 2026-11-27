package io.github.alokjaiswal075.ridegrid.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code ridegrid.notification.*}.
 *
 * @param heartbeatInterval how often each open stream gets a comment line, so proxies don't close an idle stream
 *                          and a client that went away is noticed (the write fails)
 */
@ConfigurationProperties("ridegrid.notification")
public record NotificationProperties(@DefaultValue("15s") Duration heartbeatInterval) {
}
