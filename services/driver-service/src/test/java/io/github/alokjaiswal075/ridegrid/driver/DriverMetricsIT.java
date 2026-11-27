package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.driver.app.DriverMetrics;
import io.github.alokjaiswal075.ridegrid.driver.app.Sweeps;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DriverMetricsIT extends DriverIntegrationTest {

    private static final GeoPoint HERE = new GeoPoint(12.9756, 77.6050);

    @Autowired
    DriverMetrics metrics;

    @Autowired
    Sweeps sweeps;

    @Autowired
    LiveDriverStore live;

    @Autowired
    MeterRegistry registry;

    @Autowired
    StringRedisTemplate redis;

    private RedisDriverTestSupport keys;

    @BeforeEach
    void clean() {
        keys = new RedisDriverTestSupport(redis);
        keys.clear();
    }

    @Test
    void driversAreCountedByState() {
        live.online(UUID.randomUUID(), HERE);
        UUID held = online();
        live.hold(held, UUID.randomUUID(), UUID.randomUUID(), Duration.ofSeconds(20), Duration.ofSeconds(60));
        UUID riding = online();
        UUID offer = UUID.randomUUID();
        UUID trip = UUID.randomUUID();
        live.hold(riding, offer, trip, Duration.ofSeconds(20), Duration.ofSeconds(60));
        live.confirm(riding, offer, trip);

        metrics.refresh();

        assertThat(gauge("available")).isEqualTo(1);
        assertThat(gauge("held")).isEqualTo(1);
        assertThat(gauge("on_trip")).isEqualTo(1);
    }

    @Test
    void sweptDriversAndExpiredHoldsAreCounted() {
        double silentBefore = registry.get("ridegrid.drivers.expired").counter().count();
        double holdsBefore = registry.get("ridegrid.holds.expired").counter().count();
        UUID silent = online();
        keys.lastSeenAgo(silent, 61_000);
        UUID abandoned = online();
        live.hold(abandoned, UUID.randomUUID(), UUID.randomUUID(), Duration.ofSeconds(20), Duration.ofSeconds(60));
        keys.setHoldDeadlineAgo(abandoned, 1_000);

        sweeps.sweepSilentDrivers();
        sweeps.releaseExpiredHolds();

        assertThat(registry.get("ridegrid.drivers.expired").counter().count()).isEqualTo(silentBefore + 1);
        assertThat(registry.get("ridegrid.holds.expired").counter().count()).isEqualTo(holdsBefore + 1);
    }

    private UUID online() {
        UUID driver = UUID.randomUUID();
        live.online(driver, HERE);
        return driver;
    }

    private double gauge(String state) {
        return registry.get("ridegrid.drivers").tag("state", state).gauge().value();
    }
}
