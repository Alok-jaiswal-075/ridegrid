package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverState;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverStatus;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverKeys;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore.OnlineResult;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore.PingResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** online.lua, ping.lua and offline.lua against a real Redis: every branch of each script. */
class LiveDriverStoreIT extends DriverIntegrationTest {

    private static final GeoPoint MG_ROAD = new GeoPoint(12.9756, 77.6050);
    private static final GeoPoint KORAMANGALA = new GeoPoint(12.9352, 77.6245);

    @Autowired
    LiveDriverStore live;

    @Autowired
    StringRedisTemplate redis;

    private RedisDriverTestSupport keys;
    private final UUID driver = UUID.randomUUID();

    @BeforeEach
    void clean() {
        keys = new RedisDriverTestSupport(redis);
        keys.clear();
    }

    @Test
    void goingOnlineMakesTheDriverAvailableAndSearchable() {
        assertThat(live.online(driver, MG_ROAD)).isEqualTo(OnlineResult.CAME_ONLINE);

        assertThat(live.state(driver)).isEqualTo(DriverState.AVAILABLE);
        assertAt(DriverKeys.AVAILABLE, MG_ROAD);
        assertAt(DriverKeys.ONLINE, MG_ROAD);
        assertThat(live.lastSeen(driver)).hasValueSatisfying(seen ->
                assertThat(Duration.between(seen, Instant.now()).abs()).isLessThan(Duration.ofSeconds(5)));
    }

    @Test
    void goingOnlineAgainOnlyMovesTheDriver() {
        live.online(driver, MG_ROAD);

        assertThat(live.online(driver, KORAMANGALA)).isEqualTo(OnlineResult.ALREADY_ONLINE);

        assertThat(live.state(driver)).isEqualTo(DriverState.AVAILABLE);
        assertAt(DriverKeys.AVAILABLE, KORAMANGALA);
    }

    @Test
    void comingBackOnlineMidTripKeepsTheTripAndStaysUnsearchable() {
        UUID trip = UUID.randomUUID();
        keys.setState(driver, DriverState.onTrip(trip));

        assertThat(live.online(driver, MG_ROAD)).isEqualTo(OnlineResult.ALREADY_ONLINE);

        assertThat(live.state(driver)).isEqualTo(DriverState.onTrip(trip));
        assertAt(DriverKeys.ONLINE, MG_ROAD);
        assertThat(keys.position(DriverKeys.AVAILABLE, driver)).isNull();
    }

    @Test
    void aPingFromAnOfflineDriverIsRefusedAndWritesNothing() {
        assertThat(live.ping(driver, MG_ROAD)).isEqualTo(PingResult.OFFLINE);

        assertThat(keys.position(DriverKeys.ONLINE, driver)).isNull();
        assertThat(keys.seen(driver)).isNull();
    }

    @Test
    void aPingMovesAnAvailableDriverInBothIndexes() {
        live.online(driver, MG_ROAD);
        keys.lastSeenAgo(driver, 30_000);

        assertThat(live.ping(driver, KORAMANGALA)).isEqualTo(PingResult.RECORDED);

        assertAt(DriverKeys.AVAILABLE, KORAMANGALA);
        assertAt(DriverKeys.ONLINE, KORAMANGALA);
        assertThat(keys.seen(driver)).isGreaterThan(keys.redisNowMillis() - 5_000.0);
    }

    @Test
    void aPingFromAHeldDriverUpdatesTheMapButNotTheSearchIndex() {
        keys.setState(driver, DriverState.held(UUID.randomUUID(), UUID.randomUUID()));

        assertThat(live.ping(driver, KORAMANGALA)).isEqualTo(PingResult.RECORDED);

        assertAt(DriverKeys.ONLINE, KORAMANGALA);
        assertThat(keys.position(DriverKeys.AVAILABLE, driver)).isNull();
    }

    @Test
    void goingOfflineWhileAvailableRemovesTheDriverEverywhere() {
        live.online(driver, MG_ROAD);

        live.offline(driver);

        assertThat(live.state(driver).status()).isEqualTo(DriverStatus.OFFLINE);
        assertThat(keys.position(DriverKeys.AVAILABLE, driver)).isNull();
        assertThat(keys.position(DriverKeys.ONLINE, driver)).isNull();
        assertThat(keys.seen(driver)).isNull();
    }

    @Test
    void goingOfflineWhileHeldDropsTheHold() {
        live.online(driver, MG_ROAD);
        keys.setState(driver, DriverState.held(UUID.randomUUID(), UUID.randomUUID()));
        keys.setHoldDeadlineAgo(driver, -10_000);

        live.offline(driver);

        assertThat(keys.rawState(driver)).isNull();
        assertThat(keys.holdDeadline(driver)).isNull();
    }

    @Test
    void goingOfflineMidTripKeepsTheTripButLeavesTheMap() {
        UUID trip = UUID.randomUUID();
        live.online(driver, MG_ROAD);
        keys.setState(driver, DriverState.onTrip(trip));

        live.offline(driver);

        assertThat(live.state(driver)).isEqualTo(DriverState.onTrip(trip));
        assertThat(keys.position(DriverKeys.ONLINE, driver)).isNull();
    }

    private void assertAt(String geoKey, GeoPoint expected) {
        Point point = keys.position(geoKey, driver);
        assertThat(point).as("%s has the driver", geoKey).isNotNull();
        assertThat(point.getY()).isCloseTo(expected.lat(), within(1e-4));
        assertThat(point.getX()).isCloseTo(expected.lng(), within(1e-4));
    }
}
