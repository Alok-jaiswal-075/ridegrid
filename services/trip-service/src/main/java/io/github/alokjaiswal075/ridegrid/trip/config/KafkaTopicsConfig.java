package io.github.alokjaiswal075.ridegrid.trip.config;

import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** trip-service owns the trip events topic, so it declares it. Three partitions; trips are spread by id. */
@Configuration(proxyBeanMethods = false)
public class KafkaTopicsConfig {

    @Bean
    public NewTopic tripEventsTopic() {
        return TopicBuilder.name(Topics.TRIP_EVENTS).partitions(3).replicas(1).build();
    }
}
