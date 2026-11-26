package io.github.alokjaiswal075.ridegrid.gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The limits themselves are per route in application.yaml. This supplies the key resolver every
 * RequestRateLimiter uses when its route doesn't name one.
 *
 * <p>If Redis is unreachable, the limiter lets requests through (and logs it): losing rate limiting for a while is
 * better than refusing every request.
 */
@Configuration(proxyBeanMethods = false)
public class RateLimitConfig {

    @Bean
    public KeyResolver callerKeyResolver() {
        return new CallerKeyResolver();
    }
}
