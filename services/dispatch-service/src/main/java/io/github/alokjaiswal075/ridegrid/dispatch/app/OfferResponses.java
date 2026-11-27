package io.github.alokjaiswal075.ridegrid.dispatch.app;

import io.github.alokjaiswal075.ridegrid.contracts.DriverAssigned;
import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.OfferClosed;
import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverClient.DriverDetails;
import io.github.alokjaiswal075.ridegrid.dispatch.config.DispatchProperties;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.OfferStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.OfferRepository;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * A driver answering an offer.
 *
 * <p>Accept takes the offer's row lock ({@code FOR UPDATE}) and keeps it while confirming the hold on driver-service,
 * so the expiry sweep, which skips locked rows, can't expire the offer halfway through. Whichever of the two takes the
 * row first decides the outcome.
 */
@Service
public class OfferResponses {

    public static final String OFFER_NOT_FOUND = "OFFER_NOT_FOUND";
    public static final String HOLD_LOST = "HOLD_LOST";

    private static final Logger log = LoggerFactory.getLogger(OfferResponses.class);

    private enum Outcome { ACCEPTED, HOLD_LOST }

    private final OfferRepository offers;
    private final DispatchJobRepository jobs;
    private final DriverClient drivers;
    private final DispatchEvents events;
    private final Matching matching;
    private final TransactionTemplate transactions;
    private final DispatchProperties properties;
    private final DispatchMetrics metrics;
    private final Clock clock;

    public OfferResponses(OfferRepository offers, DispatchJobRepository jobs, DriverClient drivers,
                          DispatchEvents events, Matching matching, PlatformTransactionManager transactionManager,
                          DispatchProperties properties, DispatchMetrics metrics, Clock clock) {
        this.offers = offers;
        this.jobs = jobs;
        this.drivers = drivers;
        this.events = events;
        this.matching = matching;
        this.transactions = new TransactionTemplate(transactionManager);
        this.properties = properties;
        this.metrics = metrics;
        this.clock = clock;
    }

    /**
     * @throws ApiException          404 if this isn't the caller's offer
     * @throws OfferClosedException  409 if the offer can't be accepted any more, including when the driver's hold
     *                               turned out to be gone (the trip then goes to the next driver)
     * @throws DriverServiceException 503 if driver-service didn't answer; the offer is untouched and can be retried
     */
    public Offer accept(UUID driverId, UUID offerId) {
        // Read first, outside the lock: the rider needs the driver's name and car with the assignment
        DriverDetails details = drivers.details(driverId);
        UUID[] trip = new UUID[1];
        Instant[] requestedAt = new Instant[1];
        Outcome outcome = transactions.execute(status -> {
            Offer offer = callersOffer(driverId, offerId);
            Instant now = clock.instant();
            if (!offer.isOpenAt(now)) {
                throw new OfferClosedException(offerId);
            }
            trip[0] = offer.tripId();
            DispatchJob job = jobs.findById(offer.tripId()).orElseThrow();
            requestedAt[0] = job.requestedAt();
            if (!drivers.confirm(driverId, offerId, offer.tripId())) {
                offer.expire(now);
                job.offerEnded(now.plus(properties.claimLease()), now);
                events.record(offer.tripId(), EventTypes.DISPATCH_OFFER_EXPIRED,
                        new OfferClosed(offerId, offer.tripId(), driverId, HOLD_LOST));
                return Outcome.HOLD_LOST;
            }
            offer.accept(now);
            job.assigned(now);
            events.record(offer.tripId(), EventTypes.DISPATCH_DRIVER_ASSIGNED, new DriverAssigned(offer.tripId(),
                    job.riderId(), offerId, driverId, new DriverInfo(details.displayName(), details.vehicleSummary())));
            return Outcome.ACCEPTED;
        });
        if (outcome == Outcome.HOLD_LOST) {
            metrics.offerEnded(DispatchMetrics.OfferOutcome.HOLD_LOST);
            log.info("Driver {} accepted offer {} but no longer held it; trying the next driver", driverId, offerId);
            matching.runRound(trip[0]);
            throw new OfferClosedException(offerId);
        }
        metrics.offerEnded(DispatchMetrics.OfferOutcome.ACCEPTED);
        metrics.assigned(Duration.between(requestedAt[0], clock.instant()));
        log.info("Driver {} accepted trip {}", driverId, trip[0]);
        return offers.findById(offerId).orElseThrow();
    }

    /** @throws OfferClosedException 409 if the offer already ended */
    public void decline(UUID driverId, UUID offerId) {
        UUID tripId = transactions.execute(status -> {
            Offer offer = callersOffer(driverId, offerId);
            Instant now = clock.instant();
            if (offer.status() != OfferStatus.PENDING) {
                throw new OfferClosedException(offerId);
            }
            offer.decline(now);
            jobs.findById(offer.tripId()).orElseThrow().offerEnded(now.plus(properties.claimLease()), now);
            return offer.tripId();
        });
        metrics.offerEnded(DispatchMetrics.OfferOutcome.DECLINED);
        matching.releaseQuietly(driverId, offerId);
        matching.runRound(tripId);
    }

    /** The caller's offer that is open right now, for a driver app that reconnects. */
    public Optional<Offer> current(UUID driverId) {
        return offers.findFirstByDriverIdAndStatus(driverId, OfferStatus.PENDING)
                .filter(offer -> offer.isOpenAt(clock.instant()));
    }

    private Offer callersOffer(UUID driverId, UUID offerId) {
        return offers.findByIdForUpdate(offerId)
                .filter(offer -> offer.driverId().equals(driverId))
                .orElseThrow(() -> ApiException.notFound(OFFER_NOT_FOUND, "No such offer"));
    }
}
