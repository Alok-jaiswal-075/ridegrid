package io.github.alokjaiswal075.ridegrid.dispatch.app;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.dispatch.config.DispatchProperties;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.messaging.inbox.InboxHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

/** Starts one dispatch job per requested trip. */
@Service
public class DispatchJobs {

    static final String CONSUMER = "dispatch-service";

    private static final Logger log = LoggerFactory.getLogger(DispatchJobs.class);

    private final InboxHandler inbox;
    private final DispatchJobRepository jobs;
    private final DispatchProperties properties;
    private final Clock clock;

    public DispatchJobs(InboxHandler inbox, DispatchJobRepository jobs, DispatchProperties properties, Clock clock) {
        this.inbox = inbox;
        this.jobs = jobs;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Creates the job for a {@code trip.requested}, claimed for the caller to run its first round right away.
     * A redelivered event is dropped by the inbox, and the job's primary key (the trip id) stops any other duplicate.
     *
     * @return true if a new job was created
     */
    public boolean start(EventEnvelope<TripSnapshot> requested) {
        TripSnapshot trip = requested.payload();
        AtomicBoolean created = new AtomicBoolean();
        inbox.handleOnce(CONSUMER, requested.eventId(), () -> {
            if (jobs.existsById(trip.tripId())) {
                log.info("A dispatch job for trip {} already exists", trip.tripId());
                return;
            }
            Instant now = clock.instant();
            jobs.save(DispatchJob.start(trip.tripId(), trip.riderId(), trip.pickup(), trip.dropoff(), trip.fare(),
                    requested.occurredAt(), now, now.plus(properties.claimLease())));
            created.set(true);
        });
        return created.get();
    }
}
