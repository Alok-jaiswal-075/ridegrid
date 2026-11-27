package io.github.alokjaiswal075.ridegrid.dispatch.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * {@code ridegrid.dispatch.*}: how hard and how long dispatch looks for a driver.
 *
 * @param offerTtl       how long a driver has to answer an offer
 * @param holdGrace      added to the offer time to get the hold's deadline, so the offer always expires first
 * @param maxAttempts    search rounds before giving up (a round is one search, whether or not it made an offer)
 * @param maxSearch      the longest a trip waits for a driver, whatever the rounds
 * @param retryDelay     the pause after a round that found nobody to hold
 * @param radiiKm        the search radius of each round: the list is indexed by round, the last value repeats
 * @param candidateLimit how many nearby drivers one round asks for
 * @param claimLease     how long a worker may own a job's next round before another worker can take it over
 * @param sweepInterval  how often the expiry and retry sweeps run
 * @param sweepBatch     the most offers or jobs one sweep run takes
 * @param sweepEnabled   run the sweeps on a schedule; tests turn it off and call them directly
 */
@ConfigurationProperties("ridegrid.dispatch")
public record DispatchProperties(
        @DefaultValue("15s") Duration offerTtl,
        @DefaultValue("5s") Duration holdGrace,
        @DefaultValue("5") int maxAttempts,
        @DefaultValue("90s") Duration maxSearch,
        @DefaultValue("3s") Duration retryDelay,
        @DefaultValue({"3", "3", "5", "5", "8"}) List<Double> radiiKm,
        @DefaultValue("10") int candidateLimit,
        @DefaultValue("10s") Duration claimLease,
        @DefaultValue("1s") Duration sweepInterval,
        @DefaultValue("50") int sweepBatch,
        @DefaultValue("true") boolean sweepEnabled) {

    /** The radius for a round, counting from 1. */
    public double radiusKmForRound(int round) {
        return radiiKm.get(Math.min(round, radiiKm.size()) - 1);
    }
}
