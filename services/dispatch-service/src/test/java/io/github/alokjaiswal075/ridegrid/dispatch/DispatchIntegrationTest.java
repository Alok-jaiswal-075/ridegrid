package io.github.alokjaiswal075.ridegrid.dispatch;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Base for dispatch-service ITs: containers for the whole run and one shared Spring context. */
@SpringBootTest(properties = {
        "ridegrid.security.internal-token=" + DispatchIntegrationTest.INTERNAL_TOKEN,
        "logging.level.org.apache.kafka=WARN"})
public abstract class DispatchIntegrationTest {

    static final String INTERNAL_TOKEN = "test-internal-token";

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static {
        Startables.deepStart(POSTGRES, KAFKA).join();
    }
}
