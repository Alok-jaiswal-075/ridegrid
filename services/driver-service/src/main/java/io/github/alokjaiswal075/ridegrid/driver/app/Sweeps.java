package io.github.alokjaiswal075.ridegrid.driver.app;

import io.github.alokjaiswal075.ridegrid.driver.config.DriverProperties;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * The two liveness sweeps. Both are safe to run on every instance at once: each is one atomic script that only
 * changes drivers it finds past their time, so a second run finds nothing left to do.
 */
@Service
public class Sweeps {

    private static final Logger log = LoggerFactory.getLogger(Sweeps.class);

    private final LiveDriverStore live;
    private final DriverProperties properties;
    private final DriverMetrics metrics;

    public Sweeps(LiveDriverStore live, DriverProperties properties, DriverMetrics metrics) {
        this.live = live;
        this.properties = properties;
        this.metrics = metrics;
    }

    /** @return the drivers taken off the map for going silent */
    public List<UUID> sweepSilentDrivers() {
        List<UUID> swept = live.sweepSilent(properties.staleAfter(), properties.sweepBatch());
        metrics.silentDriversSwept(swept.size());
        if (!swept.isEmpty()) {
            log.info("Took {} silent drivers off the map: {}", swept.size(), swept);
        }
        return swept;
    }

    /** @return the drivers whose hold passed its deadline without a release or confirm */
    public List<UUID> releaseExpiredHolds() {
        List<UUID> released = live.sweepExpiredHolds(properties.sweepBatch());
        metrics.holdsExpired(released.size());
        if (!released.isEmpty()) {
            log.warn("Released {} holds nobody ended (did dispatch stop mid-offer?): {}", released.size(), released);
        }
        return released;
    }
}
