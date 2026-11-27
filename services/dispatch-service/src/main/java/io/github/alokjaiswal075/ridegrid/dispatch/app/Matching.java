package io.github.alokjaiswal075.ridegrid.dispatch.app;

import io.github.alokjaiswal075.ridegrid.contracts.DispatchFailed;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.OfferCreated;
import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverClient.Candidate;
import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverClient.HoldOutcome;
import io.github.alokjaiswal075.ridegrid.dispatch.config.DispatchProperties;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.JobStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.OfferRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * One search round for one trip: find the nearest available drivers, hold the first one that can be held, and offer
 * them the trip.
 *
 * <p>The holds are HTTP calls, so they happen outside any transaction (no database lock is held while waiting on
 * the network). The offer is then recorded in one transaction that first checks the job hasn't changed since the
 * round read it. If another worker got there first, this round releases the driver it held and stops. If this
 * service dies between the hold and the record, the hold's deadline frees the driver.
 */
@Service
public class Matching {

    /** What a round did. */
    public enum Round {
        /** A driver was held and offered the trip. */
        OFFERED,
        /** Nobody could be held; the next round is scheduled after the retry delay. */
        NOBODY_FOUND,
        /** driver-service couldn't be reached; the round is retried without counting it. */
        DRIVER_SERVICE_DOWN,
        /** The limits were reached: the job FAILED and the trip will be unfulfilled. */
        GAVE_UP,
        /** The job wasn't searching, or another worker changed it meanwhile; nothing was done. */
        SKIPPED
    }

    static final String MAX_ATTEMPTS = "MAX_ATTEMPTS";
    static final String MAX_SEARCH_TIME = "MAX_SEARCH_TIME";

    private static final Logger log = LoggerFactory.getLogger(Matching.class);

    private final DispatchJobRepository jobs;
    private final OfferRepository offers;
    private final DriverClient drivers;
    private final DispatchEvents events;
    private final TransactionTemplate transactions;
    private final DispatchProperties properties;
    private final Clock clock;

    public Matching(DispatchJobRepository jobs, OfferRepository offers, DriverClient drivers, DispatchEvents events,
                    PlatformTransactionManager transactionManager, DispatchProperties properties, Clock clock) {
        this.jobs = jobs;
        this.offers = offers;
        this.drivers = drivers;
        this.events = events;
        this.transactions = new TransactionTemplate(transactionManager);
        this.properties = properties;
        this.clock = clock;
    }

    public Round runRound(UUID tripId) {
        DispatchJob job = jobs.findById(tripId).orElse(null);
        if (job == null || job.status() != JobStatus.SEARCHING) {
            return Round.SKIPPED;
        }
        long seenVersion = job.version();
        String limit = limitReached(job, clock.instant());
        if (limit != null) {
            return giveUp(tripId, seenVersion, limit);
        }
        int round = job.attempts() + 1;

        List<Candidate> candidates;
        try {
            candidates = drivers.nearby(job.pickup(), properties.radiusKmForRound(round), properties.candidateLimit());
        } catch (DriverServiceException e) {
            log.warn("Round {} for trip {} could not search: {}", round, tripId, e.getMessage());
            return retryLater(tripId, seenVersion);
        }

        Set<UUID> alreadyAsked = offers.findDriverIdsByTripId(tripId);
        Duration holdFor = properties.offerTtl().plus(properties.holdGrace());
        for (Candidate candidate : candidates) {
            if (alreadyAsked.contains(candidate.driverId())) {
                continue;
            }
            UUID offerId = UUID.randomUUID();
            HoldOutcome hold;
            try {
                hold = drivers.hold(candidate.driverId(), offerId, tripId, holdFor);
            } catch (DriverServiceException e) {
                log.warn("Could not hold driver {} for trip {}: {}", candidate.driverId(), tripId, e.getMessage());
                continue;
            }
            if (hold != HoldOutcome.HELD) {
                continue;
            }
            if (recordOffer(tripId, seenVersion, candidate, offerId)) {
                log.info("Round {} offered trip {} to driver {} ({} m away)", round, tripId, candidate.driverId(),
                        candidate.distanceMeters());
                return Round.OFFERED;
            }
            releaseQuietly(candidate.driverId(), offerId);
            return Round.SKIPPED;
        }
        return recordEmptyRound(tripId, seenVersion);
    }

    /** Five rounds, or 90 seconds, whichever comes first: a rider shouldn't wait longer to hear there's no car. */
    private String limitReached(DispatchJob job, Instant now) {
        if (job.attempts() >= properties.maxAttempts()) {
            return MAX_ATTEMPTS;
        }
        if (job.age(now).compareTo(properties.maxSearch()) >= 0) {
            return MAX_SEARCH_TIME;
        }
        return null;
    }

    private Round giveUp(UUID tripId, long seenVersion, String reason) {
        boolean failed = updateIfUnchanged(tripId, seenVersion, job -> {
            job.failed(clock.instant());
            events.record(tripId, EventTypes.DISPATCH_FAILED, new DispatchFailed(tripId, job.riderId(), reason));
        });
        if (failed) {
            log.info("Gave up finding a driver for trip {} ({})", tripId, reason);
        }
        return failed ? Round.GAVE_UP : Round.SKIPPED;
    }

    private boolean recordOffer(UUID tripId, long seenVersion, Candidate driver, UUID offerId) {
        try {
            return Boolean.TRUE.equals(transactions.execute(status -> {
                DispatchJob job = unchanged(tripId, seenVersion);
                if (job == null) {
                    return false;
                }
                Instant now = clock.instant();
                Offer offer = offers.save(Offer.open(offerId, tripId, driver.driverId(), driver.distanceMeters(), now,
                        now.plus(properties.offerTtl())));
                job.offerMade(now);
                events.record(tripId, EventTypes.DISPATCH_OFFER_CREATED, new OfferCreated(offer.id(), tripId,
                        driver.driverId(), job.riderId(), job.pickup(), job.dropoff(), job.fare(),
                        driver.distanceMeters(), offer.expiresAt()));
                return true;
            }));
        } catch (ObjectOptimisticLockingFailureException | DataIntegrityViolationException e) {
            return false;
        }
    }

    private Round recordEmptyRound(UUID tripId, long seenVersion) {
        return updateIfUnchanged(tripId, seenVersion, job -> {
            Instant now = clock.instant();
            job.nobodyFound(now.plus(properties.retryDelay()), now);
        }) ? Round.NOBODY_FOUND : Round.SKIPPED;
    }

    private Round retryLater(UUID tripId, long seenVersion) {
        return updateIfUnchanged(tripId, seenVersion, job -> {
            Instant now = clock.instant();
            job.claim(now.plus(properties.retryDelay()), now);
        }) ? Round.DRIVER_SERVICE_DOWN : Round.SKIPPED;
    }

    private boolean updateIfUnchanged(UUID tripId, long seenVersion, Consumer<DispatchJob> change) {
        try {
            return Boolean.TRUE.equals(transactions.execute(status -> {
                DispatchJob job = unchanged(tripId, seenVersion);
                if (job == null) {
                    return false;
                }
                change.accept(job);
                return true;
            }));
        } catch (ObjectOptimisticLockingFailureException e) {
            return false;
        }
    }

    /** The job, if it is still searching and no one changed it since the round started; otherwise null. */
    private DispatchJob unchanged(UUID tripId, long seenVersion) {
        return jobs.findById(tripId)
                .filter(job -> job.version() == seenVersion && job.status() == JobStatus.SEARCHING)
                .orElse(null);
    }

    void releaseQuietly(UUID driverId, UUID offerId) {
        try {
            drivers.release(driverId, offerId);
        } catch (DriverServiceException e) {
            // The hold's deadline frees the driver anyway
            log.warn("Could not release driver {} (offer {}): {}", driverId, offerId, e.getMessage());
        }
    }
}
