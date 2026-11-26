package io.github.alokjaiswal075.ridegrid.trip;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * trip-service: the ledger of rides. It quotes fares, takes trip requests, and owns every trip's lifecycle. Each
 * change is a database transaction that also records a {@code trip.*} event in the outbox.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class TripApplication {

    public static void main(String[] args) {
        SpringApplication.run(TripApplication.class, args);
    }
}
