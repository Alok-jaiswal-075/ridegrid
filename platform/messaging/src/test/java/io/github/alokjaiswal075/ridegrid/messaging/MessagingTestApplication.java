package io.github.alokjaiswal075.ridegrid.messaging;

import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;

/** A bare app with only the messaging library, a database and Kafka, the way a producing service has them. */
@SpringBootApplication
public class MessagingTestApplication {

    @Bean
    MeterRegistry meterRegistry() {
        return new SimpleMeterRegistry();
    }

    /** One partition, so the tests can rely on the order of everything sent to it. */
    @Bean
    NewTopic listenerTopic() {
        return TopicBuilder.name(RecordingListener.TOPIC).partitions(1).replicas(1).build();
    }

    @Bean
    NewTopic listenerDeadLetterTopic() {
        return TopicBuilder.name(Topics.deadLetter(RecordingListener.TOPIC)).partitions(1).replicas(1).build();
    }
}
