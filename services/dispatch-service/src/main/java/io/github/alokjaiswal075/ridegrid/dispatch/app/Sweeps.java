package io.github.alokjaiswal075.ridegrid.dispatch.app;

import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.OfferClosed;
import io.github.alokjaiswal075.ridegrid.dispatch.config.DispatchProperties;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.OfferRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The two dispatch sweeps, both safe to run on every instance at once ({@code FOR UPDATE SKIP LOCKED}):
 *
 * <ul>
 *   <li>Expiry: an offer nobody answered in time becomes EXPIRED, the driver is released, and the trip moves on to
 *   its next round.</li>
 *   <li>Retry: a searching job whose next round is due (after an empty round, or a worker that died holding the
 *   claim) is claimed and its round run.</li>
 * </ul>
 *
 * In both, the database work and the claim commit first; the HTTP calls and the next round run afterwards, outside
 * any lock.
 */
@Service
public class Sweeps {

    static final String EXPIRED = "EXPIRED";

    private static final Logger log = LoggerFactory.getLogger(Sweeps.class);

    private record Expired(UUID offerId, UUID tripId, UUID driverId) {
    }

    private final OfferRepository offers;
    private final DispatchJobRepository jobs;
    private final DispatchEvents events;
    private final Matching matching;
    private final TransactionTemplate transactions;
    private final DispatchProperties properties;
    private final DispatchMetrics metrics;
    private final Clock clock;

    public Sweeps(OfferRepository offers, DispatchJobRepository jobs, DispatchEvents events, Matching matching,
                  PlatformTransactionManager transactionManager, DispatchProperties properties,
                  DispatchMetrics metrics, Clock clock) {
        this.offers = offers;
        this.jobs = jobs;
        this.events = events;
        this.matching = matching;
        this.transactions = new TransactionTemplate(transactionManager);
        this.properties = properties;
        this.metrics = metrics;
        this.clock = clock;
    }

    /** @return how many offers expired */
    public int expireOffers() {
        return expireOffersDueBy(clock.instant());
    }

    /** @return how many jobs had a round run */
    public int retryJobs() {
        return retryJobsDueBy(clock.instant());
    }

    /** Expires offers whose deadline is before {@code now}. Tests pass a later time instead of waiting. */
    public int expireOffersDueBy(Instant now) {
        List<Expired> expired = transactions.execute(status -> {
            List<Expired> ended = new ArrayList<>();
            for (Offer offer : offers.lockDueForExpiry(now, properties.sweepBatch())) {
                offer.expire(now);
                DispatchJob job = jobs.findById(offer.tripId()).orElseThrow();
                job.offerEnded(now.plus(properties.claimLease()), now);
                events.record(offer.tripId(), EventTypes.DISPATCH_OFFER_EXPIRED,
                        new OfferClosed(offer.id(), offer.tripId(), offer.driverId(), EXPIRED));
                ended.add(new Expired(offer.id(), offer.tripId(), offer.driverId()));
            }
            return ended;
        });
        for (Expired offer : expired) {
            metrics.offerEnded(DispatchMetrics.OfferOutcome.EXPIRED);
            log.info("Offer {} to driver {} expired; trying the next driver for trip {}", offer.offerId(),
                    offer.driverId(), offer.tripId());
            matching.releaseQuietly(offer.driverId(), offer.offerId());
            matching.runRound(offer.tripId());
        }
        return expired.size();
    }

    /** Runs the rounds that are due by {@code now}. */
    public int retryJobsDueBy(Instant now) {
        List<UUID> claimed = transactions.execute(status -> {
            List<UUID> trips = new ArrayList<>();
            for (DispatchJob job : jobs.lockDueForRetry(now, properties.sweepBatch())) {
                job.claim(now.plus(properties.claimLease()), now);
                trips.add(job.tripId());
            }
            return trips;
        });
        claimed.forEach(matching::runRound);
        return claimed.size();
    }
}
