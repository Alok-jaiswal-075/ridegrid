package io.github.alokjaiswal075.ridegrid.dispatch.config;

import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverClient;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.HttpDriverClient;
import io.github.alokjaiswal075.ridegrid.web.security.RideGridSecurityProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class DriverClientConfig {

    /** Integration tests put an in-memory fake in front of it with {@code @Primary}. */
    @Bean
    public DriverClient driverClient(DriverClientProperties properties, RideGridSecurityProperties security) {
        return new HttpDriverClient(properties, security.internalToken());
    }
}
