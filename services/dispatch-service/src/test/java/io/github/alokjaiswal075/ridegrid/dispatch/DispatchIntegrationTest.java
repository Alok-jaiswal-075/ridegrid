package io.github.alokjaiswal075.ridegrid.dispatch;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base for dispatch-service ITs: Postgres and Kafka for the whole run, one shared Spring context, and an in-memory
 * driver-service in place of the HTTP client.
 */
@SpringBootTest(properties = {
        "ridegrid.security.internal-token=" + DispatchIntegrationTest.INTERNAL_TOKEN,
        "logging.level.org.apache.kafka=WARN",
        // Tests run the sweeps themselves, at chosen times
        "ridegrid.dispatch.sweep-enabled=false"})
@Import(DispatchIntegrationTest.FakeDrivers.class)
public abstract class DispatchIntegrationTest {

    static final String INTERNAL_TOKEN = "test-internal-token";

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static {
        Startables.deepStart(POSTGRES, KAFKA).join();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeDrivers {

        @Bean
        @Primary
        FakeDriverClient fakeDriverClient() {
            return new FakeDriverClient();
        }
    }
}
