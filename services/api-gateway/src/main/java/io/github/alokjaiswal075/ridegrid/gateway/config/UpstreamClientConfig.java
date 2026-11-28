package io.github.alokjaiswal075.ridegrid.gateway.config;

import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * How the gateway's HTTP client finds the services behind it.
 *
 * <p>Reactor Netty looks service names up itself and keeps each answer for as long as the DNS record allows, which
 * is 600 s with Docker's DNS. A recreated container comes back on a new address, so the gateway would keep
 * connecting to the old one, and answering 503, for up to ten minutes. Keeping answers for at most 10 s bounds that,
 * and costs one lookup per service every 10 s.
 */
@Configuration(proxyBeanMethods = false)
public class UpstreamClientConfig {

    static final Duration MAX_DNS_CACHE = Duration.ofSeconds(10);

    @Bean
    public HttpClientCustomizer shortDnsCache() {
        return client -> client.resolver(spec -> spec.cacheMaxTimeToLive(MAX_DNS_CACHE));
    }
}
