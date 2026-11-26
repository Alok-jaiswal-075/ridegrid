package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverStatus;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.util.UUID;

import static org.awaitility.Awaitility.await;

/**
 * The sweeps really run on their schedule. This context sweeps every 200 ms, so it is closed afterwards: left in
 * the context cache it would keep sweeping the drivers other tests set up.
 */
@TestPropertySource(properties = {"ridegrid.driver.sweep-enabled=true", "ridegrid.driver.sweep-interval=200ms"})
@DirtiesContext
class SweepScheduleIT extends DriverIntegrationTest {

    @Autowired
    LiveDriverStore live;

    @Autowired
    StringRedisTemplate redis;

    @Test
    void aSilentDriverIsSweptWithoutAnyoneAsking() {
        RedisDriverTestSupport keys = new RedisDriverTestSupport(redis);
        UUID driver = UUID.randomUUID();
        live.online(driver, new GeoPoint(12.9756, 77.6050));
        keys.lastSeenAgo(driver, 61_000);

        await().atMost(Duration.ofSeconds(5))
                .until(() -> live.state(driver).status() == DriverStatus.OFFLINE);
    }
}
