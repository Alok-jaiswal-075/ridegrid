package io.github.alokjaiswal075.ridegrid.messaging.kafka;

import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.messaging.MalformedEventException;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

/**
 * Builds the error handler every RideGrid listener uses.
 *
 * <p>A record that keeps failing is retried a few times in place (the partition waits, so order is kept), then
 * published to {@code <topic>.DLT} with the exception in its headers, and the partition moves on. A
 * {@link MalformedEventException} skips the retries: reading the same bytes again can't succeed.
 */
public final class KafkaErrorHandlers {

    private KafkaErrorHandlers() {
    }

    public static DefaultErrorHandler deadLettering(KafkaOperations<?, ?> template, ConsumerRetryProperties retry) {
        // A negative partition lets the producer pick one from the key, so the DLT needs no matching partition count.
        var recoverer = new DeadLetterPublishingRecoverer(template,
                (record, exception) -> new TopicPartition(Topics.deadLetter(record.topic()), -1));
        var backOff = new ExponentialBackOffWithMaxRetries(retry.retries());
        backOff.setInitialInterval(retry.retryInterval().toMillis());
        backOff.setMultiplier(retry.retryMultiplier());
        var handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(MalformedEventException.class);
        return handler;
    }
}
