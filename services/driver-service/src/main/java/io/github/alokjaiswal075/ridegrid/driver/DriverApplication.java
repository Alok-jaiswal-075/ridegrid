package io.github.alokjaiswal075.ridegrid.driver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * driver-service: owns everything about the supply side. Profiles live in Postgres. Live state (where each online
 * driver is, and whether they are free, held for an offer, or on a trip) lives in Redis, where every change is one
 * atomic Lua script.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class DriverApplication {

    public static void main(String[] args) {
        SpringApplication.run(DriverApplication.class, args);
    }
}
