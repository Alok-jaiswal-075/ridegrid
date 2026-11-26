package io.github.alokjaiswal075.ridegrid.trip;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Base for trip-service ITs: containers for the whole run and one shared Spring context. */
@SpringBootTest(properties = {
        "ridegrid.security.internal-token=" + TripIntegrationTest.INTERNAL_TOKEN,
        "logging.level.org.apache.kafka=WARN",
        // Tests run the stale-trip sweep themselves, with backdated timestamps
        "ridegrid.trip.stale.sweep-enabled=false"})
public abstract class TripIntegrationTest {

    static final String INTERNAL_TOKEN = "test-internal-token";

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static {
        Startables.deepStart(POSTGRES, REDIS, KAFKA).join();
    }
}
