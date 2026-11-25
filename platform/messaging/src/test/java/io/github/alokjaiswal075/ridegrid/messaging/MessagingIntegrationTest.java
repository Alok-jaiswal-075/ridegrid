package io.github.alokjaiswal075.ridegrid.messaging;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base for the messaging ITs: one Postgres and one Kafka for the whole run, started together, and one Spring
 * context shared by every subclass. Each test keeps to its own rows and topics, so sharing is safe.
 */
@SpringBootTest
abstract class MessagingIntegrationTest {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static {
        Startables.deepStart(POSTGRES, KAFKA).join();
    }
}
