package io.github.alokjaiswal075.ridegrid.driver.app;

import io.github.alokjaiswal075.ridegrid.driver.domain.DriverStatus;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The supply side in numbers:
 * <ul>
 *   <li>{@code ridegrid_drivers{state}}: drivers available, held for an offer, or on a trip. Read from Redis every
 *   10 s rather than on every scrape, so a scrape never waits on Redis.</li>
 *   <li>{@code ridegrid_drivers_expired_total}: drivers taken off the map for going silent.</li>
 *   <li>{@code ridegrid_holds_expired_total}: holds that reached their deadline. Dispatch normally ends every hold
 *   itself, so a rising rate here means dispatch is failing mid-offer.</li>
 * </ul>
 */
@Component
public class DriverMetrics {

    private final LiveDriverStore live;
    private final Map<DriverStatus, AtomicLong> byState = new EnumMap<>(DriverStatus.class);
    private final Counter silentDrivers;
    private final Counter expiredHolds;

    public DriverMetrics(LiveDriverStore live, MeterRegistry registry) {
        this.live = live;
        for (DriverStatus status : DriverStatus.values()) {
            if (status == DriverStatus.OFFLINE) {
                continue;
            }
            AtomicLong value = new AtomicLong();
            byState.put(status, value);
            Gauge.builder("ridegrid.drivers", value, AtomicLong::get)
                    .description("Online drivers by state")
                    .tag("state", status.name().toLowerCase(Locale.ROOT))
                    .register(registry);
        }
        this.silentDrivers = Counter.builder("ridegrid.drivers.expired")
                .description("Drivers taken off the map after going silent")
                .register(registry);
        this.expiredHolds = Counter.builder("ridegrid.holds.expired")
                .description("Holds released because their deadline passed")
                .register(registry);
    }

    @Scheduled(fixedDelayString = "${ridegrid.driver.metrics-interval:10s}")
    public void refresh() {
        live.countByState().forEach((status, count) -> byState.get(status).set(count));
    }

    public void silentDriversSwept(int count) {
        silentDrivers.increment(count);
    }

    public void holdsExpired(int count) {
        expiredHolds.increment(count);
    }
}
