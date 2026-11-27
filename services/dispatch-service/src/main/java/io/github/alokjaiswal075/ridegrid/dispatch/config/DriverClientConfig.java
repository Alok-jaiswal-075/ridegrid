package io.github.alokjaiswal075.ridegrid.dispatch.config;

import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverClient;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.HttpDriverClient;
import io.github.alokjaiswal075.ridegrid.web.security.RideGridSecurityProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
public class DriverClientConfig {

    /** Integration tests put an in-memory fake in front of it with {@code @Primary}. */
    @Bean
    public DriverClient driverClient(RestClient.Builder builder, DriverClientProperties properties,
                                     RideGridSecurityProperties security) {
        return new HttpDriverClient(builder, properties, security.internalToken());
    }
}
