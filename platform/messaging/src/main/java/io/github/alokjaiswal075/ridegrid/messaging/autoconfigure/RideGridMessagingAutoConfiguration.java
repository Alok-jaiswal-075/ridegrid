package io.github.alokjaiswal075.ridegrid.messaging.autoconfigure;

import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

/**
 * The parts of ridegrid-messaging every service gets, with or without a database: the event codec and a clock.
 * Both back off if the service defines its own.
 */
@AutoConfiguration
public class RideGridMessagingAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public EventCodec eventCodec() {
        return new EventCodec();
    }

    /** Services normally declare their own; this keeps the library usable on its own. */
    @Bean
    @ConditionalOnMissingBean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
