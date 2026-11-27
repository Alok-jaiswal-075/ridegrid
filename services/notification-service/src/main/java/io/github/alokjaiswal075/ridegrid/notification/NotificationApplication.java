package io.github.alokjaiswal075.ridegrid.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * notification-service: keeps an SSE stream open to each connected rider and driver, and pushes them the trip and
 * offer events that concern them as they arrive on Kafka. It stores nothing: a client that reconnects asks the
 * owning services for the current state.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class NotificationApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificationApplication.class, args);
    }
}
