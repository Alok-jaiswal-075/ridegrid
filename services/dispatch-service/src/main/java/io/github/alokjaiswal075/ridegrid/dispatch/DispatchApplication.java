package io.github.alokjaiswal075.ridegrid.dispatch;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * dispatch-service: finds a driver for each requested trip. It offers the trip to the nearest available driver,
 * waits up to 15 s for an answer, and moves on to the next one, widening the search, until someone accepts or the
 * limits are reached.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class DispatchApplication {

    public static void main(String[] args) {
        SpringApplication.run(DispatchApplication.class, args);
    }
}
