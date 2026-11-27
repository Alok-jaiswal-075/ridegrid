package io.github.alokjaiswal075.ridegrid.messaging.autoconfigure;

import io.github.alokjaiswal075.ridegrid.messaging.inbox.InboxCleanup;
import io.github.alokjaiswal075.ridegrid.messaging.inbox.InboxHandler;
import io.github.alokjaiswal075.ridegrid.messaging.inbox.InboxProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration;
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;

/**
 * The idempotent-consumer inbox, for services that consume events and have a database (trip and dispatch). A
 * consumer whose effects are idempotent by themselves (driver-service) sets {@code ridegrid.inbox.enabled=false}.
 */
@AutoConfiguration(
        after = {
                RideGridMessagingAutoConfiguration.class,
                JdbcClientAutoConfiguration.class,
                DataSourceTransactionManagerAutoConfiguration.class,
                TransactionAutoConfiguration.class},
        afterName = "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration")
@ConditionalOnClass(name = "org.springframework.jdbc.core.simple.JdbcClient")
@ConditionalOnBean({JdbcClient.class, PlatformTransactionManager.class})
@ConditionalOnBooleanProperty(name = "ridegrid.inbox.enabled", matchIfMissing = true)
@EnableConfigurationProperties(InboxProperties.class)
public class InboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public InboxHandler inboxHandler(JdbcClient jdbc, PlatformTransactionManager transactionManager) {
        return new InboxHandler(jdbc, new TransactionTemplate(transactionManager));
    }

    @Bean
    @ConditionalOnMissingBean
    public InboxCleanup inboxCleanup(InboxHandler inbox, InboxProperties properties, Clock clock) {
        return new InboxCleanup(inbox, properties, clock);
    }
}
