package io.github.alokjaiswal075.ridegrid.messaging;

import io.github.alokjaiswal075.ridegrid.messaging.autoconfigure.InboxAutoConfiguration;
import io.github.alokjaiswal075.ridegrid.messaging.autoconfigure.OutboxAutoConfiguration;
import io.github.alokjaiswal075.ridegrid.messaging.autoconfigure.RideGridMessagingAutoConfiguration;
import io.github.alokjaiswal075.ridegrid.messaging.inbox.InboxHandler;
import io.github.alokjaiswal075.ridegrid.messaging.outbox.OutboxPublisher;
import io.github.alokjaiswal075.ridegrid.messaging.outbox.OutboxWriter;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** The outbox and inbox are on by default where a database and Kafka exist, and a service can turn each off. */
class MessagingSwitchesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RideGridMessagingAutoConfiguration.class,
                    OutboxAutoConfiguration.class, InboxAutoConfiguration.class))
            .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
            .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
            .withBean(KafkaTemplate.class, () -> mock(KafkaTemplate.class));

    @Test
    void bothAreOnByDefault() {
        runner.run(context -> assertThat(context)
                .hasSingleBean(OutboxWriter.class)
                .hasSingleBean(OutboxPublisher.class)
                .hasSingleBean(InboxHandler.class));
    }

    @Test
    void eachCanBeTurnedOff() {
        runner.withPropertyValues("ridegrid.outbox.enabled=false", "ridegrid.inbox.enabled=false")
                .run(context -> assertThat(context)
                        .doesNotHaveBean(OutboxWriter.class)
                        .doesNotHaveBean(OutboxPublisher.class)
                        .doesNotHaveBean(InboxHandler.class)
                        .hasSingleBean(EventCodec.class));
    }
}
