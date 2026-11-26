package io.github.alokjaiswal075.ridegrid.driver;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Base for driver-service ITs: containers for the whole run and one shared Spring context. */
@SpringBootTest(properties = {
        "ridegrid.security.internal-token=" + DriverIntegrationTest.INTERNAL_TOKEN,
        "logging.level.org.apache.kafka=WARN",
        // Tests run the sweeps themselves; a background sweep would race the backdated timestamps they set up
        "ridegrid.driver.sweep-enabled=false"})
public abstract class DriverIntegrationTest {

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
