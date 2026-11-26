package io.github.alokjaiswal075.ridegrid.driver.app;

import io.github.alokjaiswal075.ridegrid.driver.config.DriverProperties;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** Puts a driver back into service when the trip that owned them is over. */
@Service
public class TripEnds {

    private static final Logger log = LoggerFactory.getLogger(TripEnds.class);

    private final LiveDriverStore live;
    private final DriverProperties properties;

    public TripEnds(LiveDriverStore live, DriverProperties properties) {
        this.live = live;
        this.properties = properties;
    }

    /** @return false if the driver had already moved on, which is normal for a repeated event */
    public boolean tripEnded(UUID driverId, UUID tripId, String why) {
        boolean freed = live.endTrip(driverId, tripId, properties.staleAfter());
        if (freed) {
            log.info("Driver {} freed after {} of trip {}", driverId, why, tripId);
        }
        return freed;
    }
}
