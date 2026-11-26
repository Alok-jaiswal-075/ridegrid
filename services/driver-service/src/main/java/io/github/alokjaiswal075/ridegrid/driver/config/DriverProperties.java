package io.github.alokjaiswal075.ridegrid.driver.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code ridegrid.driver.*}.
 *
 * @param staleAfter    a driver silent for longer can't be held, and is swept off the map
 * @param sweepInterval how often silent drivers and expired holds are swept
 * @param sweepBatch    the most drivers one sweep run handles, to keep each script short
 * @param holdGrace     added to an offer's time limit to get the hold's deadline, so the offer always expires first
 * @param sweepEnabled  run the sweeps on a schedule; tests turn it off and call them directly
 */
@ConfigurationProperties("ridegrid.driver")
public record DriverProperties(
        @DefaultValue("60s") Duration staleAfter,
        @DefaultValue("5s") Duration sweepInterval,
        @DefaultValue("500") int sweepBatch,
        @DefaultValue("5s") Duration holdGrace,
        @DefaultValue("true") boolean sweepEnabled) {
}
