package io.github.alokjaiswal075.ridegrid.messaging.autoconfigure;

import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import io.github.alokjaiswal075.ridegrid.messaging.outbox.OutboxProperties;
import io.github.alokjaiswal075.ridegrid.messaging.outbox.OutboxPublisher;
import io.github.alokjaiswal075.ridegrid.messaging.outbox.OutboxWriter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;

/**
 * The transactional outbox, for services that have both a database and Kafka (trip and dispatch). A service with
 * both that publishes nothing (driver-service) sets {@code ridegrid.outbox.enabled=false}.
 *
 * <p>It is a top-level auto-configuration rather than a nested class on purpose: Spring Boot keeps classes listed in
 * {@code AutoConfiguration.imports} out of component scanning, but not their nested classes, so a nested
 * {@code @Configuration} could be picked up early by a scan and judge its conditions before the beans exist.
 */
@AutoConfiguration(
        after = {
                RideGridMessagingAutoConfiguration.class,
                JdbcClientAutoConfiguration.class,
                DataSourceTransactionManagerAutoConfiguration.class,
                TransactionAutoConfiguration.class,
                KafkaAutoConfiguration.class},
        afterName = "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration")
@ConditionalOnClass(name = "org.springframework.jdbc.core.simple.JdbcClient")
@ConditionalOnBean({JdbcClient.class, PlatformTransactionManager.class, KafkaTemplate.class})
@ConditionalOnBooleanProperty(name = "ridegrid.outbox.enabled", matchIfMissing = true)
@EnableConfigurationProperties(OutboxProperties.class)
public class OutboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public OutboxWriter outboxWriter(JdbcClient jdbc, EventCodec codec, Clock clock, ObjectProvider<Tracer> tracer,
                                     ObjectProvider<Propagator> propagator) {
        return new OutboxWriter(jdbc, codec, clock, tracerOrNoop(tracer), propagatorOrNoop(propagator));
    }

    @Bean
    @ConditionalOnMissingBean
    public OutboxPublisher outboxPublisher(JdbcClient jdbc, PlatformTransactionManager transactionManager,
                                           KafkaTemplate<String, String> kafka, OutboxProperties properties,
                                           Clock clock, Environment environment,
                                           ObjectProvider<MeterRegistry> meters, ObjectProvider<Tracer> tracer,
                                           ObjectProvider<Propagator> propagator) {
        // Advisory locks are per database, and each service has its own, so the key only has to be stable.
        String lockName = "ridegrid-outbox:" + environment.getProperty("spring.application.name", "service");
        return new OutboxPublisher(jdbc, new TransactionTemplate(transactionManager), kafka, properties, clock,
                lockName.hashCode(), meters.getIfAvailable(() -> Metrics.globalRegistry), tracerOrNoop(tracer),
                propagatorOrNoop(propagator));
    }

    /** Without a tracing setup (no OpenTelemetry on the classpath) events are written and sent untraced. */
    private static Tracer tracerOrNoop(ObjectProvider<Tracer> tracer) {
        return tracer.getIfAvailable(() -> Tracer.NOOP);
    }

    private static Propagator propagatorOrNoop(ObjectProvider<Propagator> propagator) {
        return propagator.getIfAvailable(() -> Propagator.NOOP);
    }
}
