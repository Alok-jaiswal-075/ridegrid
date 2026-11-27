package io.github.alokjaiswal075.ridegrid.dispatch.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code ridegrid.dispatch.driver-service.*}: how dispatch reaches driver-service.
 *
 * @param url            driver-service's base URL
 * @param connectTimeout fail fast when driver-service is down
 * @param readTimeout    the longest dispatch waits for an answer; a matching round must not hang
 */
@ConfigurationProperties("ridegrid.dispatch.driver-service")
public record DriverClientProperties(
        @DefaultValue("http://localhost:8082") String url,
        @DefaultValue("1s") Duration connectTimeout,
        @DefaultValue("2s") Duration readTimeout) {
}
