package io.github.alokjaiswal075.ridegrid.trip.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code ridegrid.trip.stale.*}: when the system gives up on a trip that stopped moving.
 *
 * @param requestedTimeout  a trip still waiting for a driver after this is cancelled; dispatch normally gives up
 *                          within 90 s, so this only fires when dispatch itself is down
 * @param assignedTimeout   a driver assigned or arrived but not starting for this long: the trip is cancelled
 * @param inProgressAlert   rides longer than this are logged for a person to look at, never changed automatically
 * @param sweepInterval     how often the sweep runs
 * @param batch             the most trips one run cancels
 * @param sweepEnabled      run the sweep on a schedule; tests turn it off and call it directly
 */
@ConfigurationProperties("ridegrid.trip.stale")
public record StaleTripProperties(
        @DefaultValue("10m") Duration requestedTimeout,
        @DefaultValue("30m") Duration assignedTimeout,
        @DefaultValue("3h") Duration inProgressAlert,
        @DefaultValue("60s") Duration sweepInterval,
        @DefaultValue("100") int batch,
        @DefaultValue("true") boolean sweepEnabled) {
}
