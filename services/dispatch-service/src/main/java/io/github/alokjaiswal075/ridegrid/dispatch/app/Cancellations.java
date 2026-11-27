package io.github.alokjaiswal075.ridegrid.dispatch.app;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.OfferClosed;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.OfferStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.OfferRepository;
import io.github.alokjaiswal075.ridegrid.messaging.inbox.InboxHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Stops the search when the rider (or the system) cancels the trip. A pending offer is locked the way an accept
 * locks it, so the cancellation and an accept can't both win: if the accept got there first, the job is ASSIGNED and
 * this leaves it alone (trip-service then frees the driver).
 */
@Service
public class Cancellations {

    static final String TRIP_CANCELLED = "TRIP_CANCELLED";

    private static final Logger log = LoggerFactory.getLogger(Cancellations.class);

    private final InboxHandler inbox;
    private final DispatchJobRepository jobs;
    private final OfferRepository offers;
    private final DispatchEvents events;
    private final Matching matching;
    private final DispatchMetrics metrics;
    private final Clock clock;

    public Cancellations(InboxHandler inbox, DispatchJobRepository jobs, OfferRepository offers,
                         DispatchEvents events, Matching matching, DispatchMetrics metrics, Clock clock) {
        this.inbox = inbox;
        this.jobs = jobs;
        this.offers = offers;
        this.events = events;
        this.matching = matching;
        this.metrics = metrics;
        this.clock = clock;
    }

    public void tripCancelled(EventEnvelope<TripSnapshot> cancelled) {
        AtomicReference<Offer> openOffer = new AtomicReference<>();
        inbox.handleOnce(DispatchJobs.CONSUMER, cancelled.eventId(), () -> {
            Optional<DispatchJob> job = jobs.findById(cancelled.payload().tripId());
            if (job.isEmpty()) {
                return;
            }
            Instant now = clock.instant();
            offers.findFirstByTripIdAndStatus(job.get().tripId(), OfferStatus.PENDING).ifPresent(offer -> {
                offer.cancel(now);
                events.record(offer.tripId(), EventTypes.DISPATCH_OFFER_CANCELLED,
                        new OfferClosed(offer.id(), offer.tripId(), offer.driverId(), TRIP_CANCELLED));
                openOffer.set(offer);
            });
            if (job.get().cancel(now)) {
                log.info("Stopped dispatching cancelled trip {}", job.get().tripId());
            } else {
                log.info("Trip {} was cancelled after its search ended ({})", job.get().tripId(),
                        job.get().status());
            }
        });
        Offer offer = openOffer.get();
        if (offer != null) {
            metrics.offerEnded(DispatchMetrics.OfferOutcome.CANCELLED);
            matching.releaseQuietly(offer.driverId(), offer.id());
        }
    }
}
