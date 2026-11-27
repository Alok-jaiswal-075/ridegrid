package io.github.alokjaiswal075.ridegrid.dispatch.config;

import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** dispatch-service owns the dispatch events topic. Keyed by trip id, like the trip events. */
@Configuration(proxyBeanMethods = false)
public class KafkaTopicsConfig {

    @Bean
    public NewTopic dispatchEventsTopic() {
        return TopicBuilder.name(Topics.DISPATCH_EVENTS).partitions(3).replicas(1).build();
    }
}
