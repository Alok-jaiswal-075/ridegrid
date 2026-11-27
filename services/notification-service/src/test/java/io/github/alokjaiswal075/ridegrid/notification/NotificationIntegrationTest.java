package io.github.alokjaiswal075.ridegrid.notification;

import com.nimbusds.jose.JOSEException;
import io.github.alokjaiswal075.ridegrid.security.RideGridJwt;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.testcontainers.kafka.KafkaContainer;

/** Base for notification ITs: the real server on a random port, Kafka, and tokens from a test key. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "logging.level.org.apache.kafka=WARN",
        // A fast heartbeat, so the tests see it and notice closed streams quickly
        "ridegrid.notification.heartbeat-interval=300ms"})
@Import(NotificationIntegrationTest.TestKeys.class)
public abstract class NotificationIntegrationTest {

    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.0");

    static {
        KAFKA.start();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestKeys {

        @Bean
        @Primary
        JwtDecoder testJwtDecoder() throws JOSEException {
            return RideGridJwt.decoderFromPublicKey(TestTokens.KEY.toRSAPublicKey(), "ridegrid-identity");
        }
    }
}
