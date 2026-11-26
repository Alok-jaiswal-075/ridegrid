package io.github.alokjaiswal075.ridegrid.driver.app;

import io.github.alokjaiswal075.ridegrid.driver.config.DriverProperties;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore.HoldResult;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;

/**
 * The three steps of an offer, as seen from the driver's side: hold before offering, then release (declined,
 * expired, cancelled) or confirm (accepted).
 */
@Service
public class DriverHolds {

    public static final String HOLD_LOST = "HOLD_LOST";

    private final LiveDriverStore live;
    private final DriverProperties properties;

    public DriverHolds(LiveDriverStore live, DriverProperties properties) {
        this.live = live;
        this.properties = properties;
    }

    /** @param ttl how long dispatch may keep the driver; dispatch sends its offer time limit plus a grace period */
    public HoldResult hold(UUID driverId, UUID offerId, UUID tripId, Duration ttl) {
        return live.hold(driverId, offerId, tripId, ttl, properties.staleAfter());
    }

    public void release(UUID driverId, UUID offerId) {
        live.release(driverId, offerId);
    }

    /** @throws ApiException 409 {@code HOLD_LOST} if the hold for this offer and trip no longer exists */
    public void confirm(UUID driverId, UUID offerId, UUID tripId) {
        if (!live.confirm(driverId, offerId, tripId)) {
            throw ApiException.conflict(HOLD_LOST, "The driver is no longer held for this offer");
        }
    }
}
