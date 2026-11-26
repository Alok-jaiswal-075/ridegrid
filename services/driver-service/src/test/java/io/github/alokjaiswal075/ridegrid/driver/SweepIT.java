package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.driver.app.Sweeps;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverState;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverStatus;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverKeys;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** sweep-silent.lua and sweep-holds.lua, with backdated timestamps instead of waiting. */
class SweepIT extends DriverIntegrationTest {

    private static final GeoPoint HERE = new GeoPoint(12.9756, 77.6050);
    private static final Duration STALE_AFTER = Duration.ofSeconds(60);

    @Autowired
    Sweeps sweeps;

    @Autowired
    LiveDriverStore live;

    @Autowired
    StringRedisTemplate redis;

    private RedisDriverTestSupport keys;

    @BeforeEach
    void clean() {
        keys = new RedisDriverTestSupport(redis);
        keys.clear();
    }

    @Test
    void aSilentAvailableDriverGoesOffline() {
        UUID silent = online();
        keys.lastSeenAgo(silent, 61_000);
        UUID pinging = online();

        assertThat(sweeps.sweepSilentDrivers()).containsExactly(silent);

        assertThat(live.state(silent).status()).isEqualTo(DriverStatus.OFFLINE);
        assertThat(keys.position(DriverKeys.ONLINE, silent)).isNull();
        assertThat(keys.position(DriverKeys.AVAILABLE, silent)).isNull();
        assertThat(keys.seen(silent)).isNull();
        assertThat(live.state(pinging)).as("a driver still pinging is untouched").isEqualTo(DriverState.AVAILABLE);
    }

    @Test
    void aSilentHeldDriverLosesTheHold() {
        UUID driver = online();
        live.hold(driver, UUID.randomUUID(), UUID.randomUUID(), Duration.ofSeconds(20), STALE_AFTER);
        keys.lastSeenAgo(driver, 61_000);

        sweeps.sweepSilentDrivers();

        assertThat(keys.rawState(driver)).isNull();
        assertThat(keys.holdDeadline(driver)).isNull();
    }

    @Test
    void aSilentDriverMidTripKeepsTheTrip() {
        UUID driver = online();
        UUID trip = UUID.randomUUID();
        UUID offer = UUID.randomUUID();
        live.hold(driver, offer, trip, Duration.ofSeconds(20), STALE_AFTER);
        live.confirm(driver, offer, trip);
        keys.lastSeenAgo(driver, 61_000);

        sweeps.sweepSilentDrivers();

        assertThat(live.state(driver)).isEqualTo(DriverState.onTrip(trip));
        assertThat(keys.position(DriverKeys.ONLINE, driver)).as("but leaves the map").isNull();
    }

    @Test
    void aHoldPastItsDeadlineIsReleased() {
        UUID abandoned = online();
        live.hold(abandoned, UUID.randomUUID(), UUID.randomUUID(), Duration.ofSeconds(20), STALE_AFTER);
        keys.setHoldDeadlineAgo(abandoned, 1_000);
        UUID current = online();
        UUID currentOffer = UUID.randomUUID();
        UUID currentTrip = UUID.randomUUID();
        live.hold(current, currentOffer, currentTrip, Duration.ofSeconds(20), STALE_AFTER);

        assertThat(sweeps.releaseExpiredHolds()).containsExactly(abandoned);

        assertThat(live.state(abandoned)).isEqualTo(DriverState.AVAILABLE);
        assertThat(keys.position(DriverKeys.AVAILABLE, abandoned)).as("searchable again").isNotNull();
        assertThat(live.state(current)).isEqualTo(DriverState.held(currentOffer, currentTrip));
    }

    @Test
    void aLeftoverDeadlineForADriverWhoMovedOnChangesNothing() {
        UUID driver = online();
        UUID trip = UUID.randomUUID();
        UUID offer = UUID.randomUUID();
        live.hold(driver, offer, trip, Duration.ofSeconds(20), STALE_AFTER);
        live.confirm(driver, offer, trip);
        keys.setHoldDeadlineAgo(driver, 1_000);

        sweeps.releaseExpiredHolds();

        assertThat(live.state(driver)).isEqualTo(DriverState.onTrip(trip));
        assertThat(keys.holdDeadline(driver)).isNull();
    }

    @Test
    void eachRunHandlesABoundedBatch() {
        for (int i = 0; i < 3; i++) {
            keys.lastSeenAgo(online(), 61_000);
        }

        assertThat(live.sweepSilent(STALE_AFTER, 2)).hasSize(2);
        assertThat(live.sweepSilent(STALE_AFTER, 2)).hasSize(1);
        assertThat(live.sweepSilent(STALE_AFTER, 2)).isEmpty();
    }

    private UUID online() {
        UUID driver = UUID.randomUUID();
        live.online(driver, HERE);
        return driver;
    }
}
