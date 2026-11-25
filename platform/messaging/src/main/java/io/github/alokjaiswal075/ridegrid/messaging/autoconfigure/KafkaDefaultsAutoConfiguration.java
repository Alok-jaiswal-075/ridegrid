package io.github.alokjaiswal075.ridegrid.messaging.autoconfigure;

import io.github.alokjaiswal075.ridegrid.messaging.kafka.ConsumerRetryProperties;
import io.github.alokjaiswal075.ridegrid.messaging.kafka.KafkaErrorHandlers;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaConsumerFactoryCustomizer;
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;

import java.util.HashMap;
import java.util.Map;

/**
 * Kafka settings every RideGrid service shares. Each default applies only when the service hasn't set the key
 * itself under {@code spring.kafka.*}.
 *
 * <ul>
 *   <li>Producers: {@code acks=all} and idempotence, so a retried send is neither lost nor duplicated in the log;
 *   {@code max.block.ms=10s}, so a send to an unreachable broker fails in seconds instead of blocking a minute.</li>
 *   <li>Consumers: {@code auto.offset.reset=earliest}, so a service's group that starts after events were published
 *   still reads them. Notification-service sets {@code latest} because it only pushes live updates.</li>
 *   <li>Listeners: retries with backoff, then the dead-letter topic (see {@link KafkaErrorHandlers}).</li>
 * </ul>
 */
@AutoConfiguration(after = KafkaAutoConfiguration.class)
@ConditionalOnBean(KafkaTemplate.class)
@EnableConfigurationProperties(ConsumerRetryProperties.class)
public class KafkaDefaultsAutoConfiguration {

    @Bean
    public DefaultKafkaProducerFactoryCustomizer rideGridProducerDefaults() {
        return factory -> factory.updateConfigs(missing(factory.getConfigurationProperties(), Map.of(
                ProducerConfig.ACKS_CONFIG, "all",
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true,
                ProducerConfig.MAX_BLOCK_MS_CONFIG, 10_000)));
    }

    @Bean
    public DefaultKafkaConsumerFactoryCustomizer rideGridConsumerDefaults() {
        return factory -> factory.updateConfigs(missing(factory.getConfigurationProperties(), Map.of(
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest")));
    }

    @Bean
    @ConditionalOnMissingBean(CommonErrorHandler.class)
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<?, ?> template, ConsumerRetryProperties retry) {
        return KafkaErrorHandlers.deadLettering(template, retry);
    }

    private static Map<String, Object> missing(Map<String, Object> configured, Map<String, Object> defaults) {
        Map<String, Object> result = new HashMap<>();
        defaults.forEach((key, value) -> {
            if (!configured.containsKey(key)) {
                result.put(key, value);
            }
        });
        return result;
    }
}
