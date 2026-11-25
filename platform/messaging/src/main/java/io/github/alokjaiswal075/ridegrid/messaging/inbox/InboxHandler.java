package io.github.alokjaiswal075.ridegrid.messaging.inbox;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Applies each event at most once per consumer, which turns Kafka's at-least-once delivery into an effect that
 * happens once.
 *
 * <p>In one transaction it inserts {@code (consumer, eventId)} into {@code processed_events} and runs the work. If the
 * row was already there, the event was applied before and the work is skipped. If the work throws, the insert rolls
 * back with it, so the redelivered event is tried again. Two deliveries racing each other are serialized by the
 * primary key: the second insert waits for the first transaction and then finds the row.
 */
public class InboxHandler {

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;

    public InboxHandler(JdbcClient jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    /**
     * @param consumer a stable name for the code applying the event, for example {@code trip-service}; two consumers
     *                 in one database each apply the same event once
     * @return true if the work ran, false if the event had already been applied
     */
    public boolean handleOnce(String consumer, UUID eventId, Runnable work) {
        Boolean applied = transactions.execute(status -> {
            int inserted = jdbc.sql("""
                            INSERT INTO processed_events (consumer, event_id) VALUES (?, ?)
                            ON CONFLICT DO NOTHING
                            """)
                    .param(consumer)
                    .param(eventId)
                    .update();
            if (inserted == 0) {
                return false;
            }
            work.run();
            return true;
        });
        return Boolean.TRUE.equals(applied);
    }

    /**
     * Forgets events processed before the cutoff. Safe once the cutoff is older than the topic's retention, because
     * Kafka can no longer redeliver those events.
     *
     * @return how many rows were deleted
     */
    public int deleteProcessedBefore(Instant cutoff) {
        return jdbc.sql("DELETE FROM processed_events WHERE processed_at < ?")
                .param(OffsetDateTime.ofInstant(cutoff, ZoneOffset.UTC))
                .update();
    }
}
